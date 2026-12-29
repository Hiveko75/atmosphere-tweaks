"""Offline regression checks. Run from the repository root with python -m unittest discover -s tools."""
import importlib
from pathlib import Path
import struct
import subprocess
import sys
import unittest
from unittest.mock import MagicMock, patch

import check_release_tag
import compare_haze_table
import make_cloud_shaders
import retile_end_veil


class Workflows(unittest.TestCase):
    def test_pinned_actions_and_manual_packaging(self):
        for name in ("build", "release", "sonar"):
            workflow = Path(f".github/workflows/{name}.yml").read_text(encoding="utf-8")
            actions = [line.split("uses:", 1)[1].split()[0] for line in workflow.splitlines() if "uses:" in line]
            self.assertTrue(actions)
            for action in actions:
                self.assertRegex(action, r"^[^@]+@[0-9a-f]{40}$")
            if name != "sonar":
                triggers = workflow.split("\non:", 1)[1].split("\npermissions:", 1)[0]
                self.assertEqual([line for line in triggers.splitlines() if line.startswith("  ") and not line.startswith("   ")],
                                 ["  workflow_dispatch:"])


class ReleaseTags(unittest.TestCase):
    commit = "a" * 40
    other = "b" * 40
    ref = "refs/tags/v1.0.0"

    def check_remote(self, output):
        with patch("subprocess.check_output", return_value=output) as query:
            check_release_tag.check("v1.0.0", self.commit)
            query.assert_called_once_with([check_release_tag.git_executable(), "ls-remote", "origin", self.ref, self.ref + "^{}"], text=True)

    def test_new_and_existing(self):
        self.check_remote("")
        self.check_remote(f"{self.commit}\t{self.ref}\n")
        self.check_remote(f"{self.other}\t{self.ref}\n{self.commit}\t{self.ref}^{{}}\n")

    def test_mismatch_and_unavailable_remote(self):
        for output in (f"{self.other}\t{self.ref}\n", f"{self.commit}\t{self.ref}\n{self.other}\t{self.ref}^{{}}\n"):
            with self.assertRaises(ValueError):
                self.check_remote(output)
        with patch("subprocess.check_output", side_effect=subprocess.CalledProcessError(1, "git")), \
                self.assertRaises(subprocess.CalledProcessError):
            check_release_tag.check("v1.0.0", self.commit)

    def test_replacement_moves_only_the_current_version(self):
        def replace(output, version):
            with patch("subprocess.check_output", return_value=output), patch("builtins.print") as shown:
                check_release_tag.check("v1.0.0", self.commit, version)
                return shown
        for output in (f"{self.other}\t{self.ref}\n", f"{self.commit}\t{self.ref}\n{self.other}\t{self.ref}^{{}}\n"):
            text = replace(output, "v1.0.0").call_args.args[0]
            self.assertIn(self.other, text)
            self.assertIn(self.commit, text)
            with self.assertRaises(ValueError):
                replace(output, "v1.1.0")
        for output in ("", f"{self.commit}\t{self.ref}\n"):
            replace(output, "v1.1.0").assert_not_called()

    def test_invalid_input_never_reaches_remote(self):
        with patch("subprocess.check_output") as query:
            for tag in ("", "-option", "v1\nv2", 'v1"', "v1;v2", "a..b", "v1.lock", "v1/", "$(bad)"):
                with self.assertRaises((ValueError, subprocess.CalledProcessError)):
                    check_release_tag.check(tag, self.commit)
            query.assert_not_called()

    def test_workflow(self):
        workflow = Path(".github/workflows/release.yml").read_text(encoding="utf-8")
        first, last = workflow.split("- name: Create release")
        strict = 'python3 tools/check_release_tag.py "$TAG" "$GITHUB_SHA"\n'
        moving = strict[:-1] + ' "$VERSION"\n'
        for part in (first, last):
            self.assertEqual((part.count(strict), part.count(moving)), (1, 1))
        self.assertIn('if [ "$REPLACE" = "true" ]; then\n            ' + moving, first)
        # The old release and its tag go only after the build, the notes and a second look at the tag.
        steps = ['[ -s notes.md ]', 'if [ "$REPLACE" != "true" ]; then echo "release $TAG exists"; exit 1; fi', moving,
                 'gh release delete "$TAG" --yes --cleanup-tag', "else", strict, "gh release create"]
        places = [last.index(step) for step in steps]
        self.assertEqual(places, sorted(places))
        self.assertEqual(workflow.count("--cleanup-tag"), 1)
        for line in workflow.splitlines():
            if "inputs.tag" in line:
                self.assertTrue(line.strip().startswith("REQUESTED_TAG:"))


class OfflineBuilder(unittest.TestCase):
    def test_source_folders_come_from_the_version_file(self):
        builder = Path("Build.java").read_text(encoding="utf-8")
        self.assertIn('getProperty("folders")', builder)
        self.assertIn('compile(classes,sources("src/main/java","java"))', builder)
        self.assertIn('compile(tests,sources("src/test/java","test"))', builder)
        for folder in Path("platform").iterdir():
            self.assertNotIn(folder.name + "/", builder)


class RainRingComparison(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        modules = {name: MagicMock() for name in ("moderngl", "numpy", "PIL")}
        with patch.dict(sys.modules, modules), patch.object(sys, "argv", ["comparison", "client.jar", "pack"]), patch("zipfile.ZipFile"):
            sys.modules.pop("compare_particles", None)
            cls.script = importlib.import_module("compare_particles")

    def test_strip_diagonal_preserves_winding_and_area(self):
        corners = ((0, 0), (1, 0), (1, 1), (0, 1))
        self.assertEqual(self.script.PACK_QUAD, (0, 1, 2, 2, 3, 0))
        for indices, diagonal in ((self.script.PACK_QUAD, {0, 2}), (self.script.RAIN_STRIP, {1, 3})):
            self.assertEqual(set(indices[:3]) & set(indices[3:]), diagonal)
            for triangle in (indices[:3], indices[3:]):
                (x, y), (u, v), (s, t) = (corners[i] for i in triangle)
                self.assertEqual((u - x) * (t - y) - (v - y) * (s - x), 1)

    def test_matched_images_keep_strict_limits(self):
        self.assertTrue(self.script.matched_images_ok(0, 0, 101))
        self.assertFalse(self.script.matched_images_ok(1 / 255, 0, 101))
        self.assertFalse(self.script.matched_images_ok(0, .01 / 255, 101))
        self.assertFalse(self.script.matched_images_ok(0, 0, 100))

    def test_original_rain_limits(self):
        self.assertTrue(self.script.original_rain_ok(17, 129.009 / 255))
        self.assertTrue(self.script.original_rain_ok(20, 130 / 255))
        self.assertFalse(self.script.original_rain_ok(21, 0.1))
        self.assertFalse(self.script.original_rain_ok(1, 131 / 255))

    def test_rain_time_tracks_absolute_float32(self):
        for partial in (0.0, 0.1, 0.33333, 0.5, 0.99999):
            expected = struct.pack("f", self.script.NOW + partial)
            instant = self.script.NOW + self.script.rain_partial(partial)
            self.assertEqual(instant, struct.unpack("f", expected)[0])

    def test_rain_frame_boundaries(self):
        # A ten-tick ring born one tick ago enters its second of eight frames at partial 0.25.
        # At time 5000 one float32 step is 1/2048 of a tick.
        for offset, frame in ((-1 / 2048, 0), (-1 / 8192, 1), (0, 1), (1 / 2048, 1)):
            age = 1 + self.script.rain_partial(0.25 + offset)
            self.assertEqual(int(age * 8 / 10), frame)


class ResidentPictures(unittest.TestCase):
    def setUp(self):
        # Load the real comparison loop without a Minecraft jar, EGL context or graphics packages.
        modules = {name: MagicMock() for name in ("moderngl", "numpy", "OpenGL")}
        modules["numpy"].eye.return_value.tobytes.return_value = bytes(64)
        with patch.dict(sys.modules, modules), patch.object(sys, "argv", ["comparison", "client.jar"]), patch("zipfile.ZipFile"):
            sys.modules.pop("resident_buffer_test", None)
            self.script = importlib.import_module("resident_buffer_test")
        self.script.program = MagicMock()
        self.script.bind_texels = MagicMock()
        self.script.uniform_blocks = MagicMock()
        self.script.instances = MagicMock()

    def views(self, block):
        return [struct.unpack("4i", call.args[2][block][-16:])
                for call in self.script.uniform_blocks.call_args_list]

    def test_haze_preserves_empty_ring_space(self):
        a, b = b"a" * 64, b"b" * 64
        self.script.pictures("haze", "Haze", self.script.LIGHTNING, [[a], [], [b]], [3, 5, 4], 0.5, True)
        self.assertEqual(self.views("HazeView"), [(0, 3, 0, 0), (0, 4, 32, 0)])
        data = self.script.bind_texels.call_args.args[2]
        self.assertEqual(data, a + b"\xff" * (7 * 64) + b + b"\xff" * (3 * 64))
        self.assertEqual([call.args[1] for call in self.script.instances.call_args_list], [1, 1])

    def test_wrapped_haze_uses_each_ring_capacity(self):
        pair = [b"a" * 64, b"b" * 64]
        self.script.pictures("haze", "Haze", self.script.LIGHTNING, [pair, pair, []], [3, 5, 4], 0.5, True, first=1)
        self.assertEqual(self.views("HazeView"), [(2, 3, 0, 0), (4, 5, 12, 0)])

    def test_missing_ring_limit_is_rejected(self):
        with self.assertRaises(ValueError):
            self.script.pictures("haze", "Haze", self.script.LIGHTNING, [[], []], [3], 0.5, True)
        self.script.bind_texels.assert_not_called()

    def test_rain_wraps_from_last_slot(self):
        a, b = b"a" * 64, b"b" * 64
        self.script.pictures("rain_ring", "Ring", self.script.TRANSLUCENT, [[a, b]], [4], 0.5, True, first=1)
        self.assertEqual(self.views("RingView"), [(3, 4, 0, 0)])
        self.assertEqual(self.script.bind_texels.call_args.args[2], b + b"\xff" * 128 + a)
        self.script.instances.assert_called_once_with(self.script.program.return_value, 2)


class ShaderTools(unittest.TestCase):
    def test_readme_roof_map_dimensions(self):
        readme = Path("README.md").read_text(encoding="utf-8")
        self.assertIn("8 \u00d7 8 chunks", readme)

    def test_offsets_follow_java(self):
        text = Path("src/main/java/io/github/hiveko/atmospheretweaks/Haze.java").read_text(encoding="utf-8")
        self.assertEqual(compare_haze_table.java_lifts(text)["END"], 2.5)
        self.assertEqual(compare_haze_table.java_lifts(text.replace("END ? 2.5", "END ? 3.5"))["END"], 3.5)
        with self.assertRaises(ValueError):
            compare_haze_table.java_lifts("")

    def test_clouds_take_their_number_when_the_alpha_was_replaced(self):
        for root in ("src/main", "platform/blaze3d"):
            shaders = Path(root, "resources/assets/atmosphere-tweaks/shaders")
            block = (shaders / "include/atmosphere_globals.glsl").read_text(encoding="utf-8")
            names = [line.split()[1] for line in block.splitlines() if line.startswith(("    float ", "    vec3 "))]
            self.assertEqual(names, ["PolySunAngle;", "PolyDayTime;", "RainNumber;", "CloudNumber;", "CloudFogShift;"])
            for variant in ("lit", "soft"):
                vertex = (shaders / f"core/clouds_{variant}.vsh").read_text(encoding="utf-8")
                self.assertIn("atmosphere_globals.glsl", vertex)
                steps = ["float cloudNumber = CloudColor.a * 255.0;", "if (cloudNumber > 202.5 && CloudNumber > 0.0) cloudNumber = CloudNumber;", "CloudsLeft = "]
                places = [vertex.index(step) for step in steps]
                self.assertEqual(places, sorted(places))

    def test_invalid_sizes_do_not_rewrite_tables(self):
        with patch.object(Path, "write_text") as write:
            for size in ("0", "-1", "3"):
                with patch.object(sys, "argv", ["retile_end_veil.py", size]), self.assertRaises(SystemExit):
                    retile_end_veil.main()
            write.assert_not_called()

    def test_obsolete_override(self):
        shared = {"core/clouds_lit.fsh": "common"}
        with patch("os.path.isfile", return_value=True):
            with self.assertRaises(SystemExit):
                make_cloud_shaders.check_overrides("platform/mc26.3", {}, shared)
            make_cloud_shaders.check_overrides("platform/mc26.3", shared, shared)


if __name__ == "__main__":
    unittest.main()
