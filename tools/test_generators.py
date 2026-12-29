"""Regression tests for the offline generators. No pack checkout or graphics driver required."""
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import Mock, patch

import compare_haze_table
import make_cloud_shaders as clouds
import make_old_shaders as legacy
import make_sky_table as sky
import retile_end_veil as veil
import test_support
import tool_inputs


def expression(program):
    """Recover a source expression from a checked-in postfix program for an independent round trip."""
    stack = []
    variables = {"rain": "g.rain", "time": "g.dayTime()", "v": "v"}
    for token in program:
        if isinstance(token, (int, float)):
            stack.append(str(token))
        elif token.startswith("#"):
            stack.append("0x" + token[1:])
        elif token in variables:
            stack.append(variables[token])
        elif token == "neg":
            stack.append(f"(-{stack.pop()})")
        elif token in ("+", "-", "*", "/", "%"):
            right = stack.pop()
            stack.append(f"({stack.pop()} {token} {right})")
        else:
            count = sky.CALLS[token]
            args = stack[-count:]
            del stack[-count:]
            stack.append(f"{token}({', '.join(args)})")
    result, = stack
    return result


class SkyExpressions(unittest.TestCase):
    def test_saved_colours_and_distances(self):
        path = Path("src/main/resources/assets/atmosphere-tweaks/atmosphere/sky.json")
        programs = json.loads(path.read_text(encoding="utf-8"))["programs"]
        formulas = [expression(program) for program in programs]
        for source, program in zip(formulas, programs):
            if len(program) == 1 and isinstance(program[0], (float, int)):
                self.assertEqual(sky.constant(program[0]), program)
            else:
                self.assertEqual(sky.steps(source), program)
        cases = json.loads(Path("src/test/resources/sky_expected.json").read_text(encoding="utf-8"))
        self.assertEqual(len(cases), 1500)
        for index, time, rain, base, expected in cases:
            self.assertEqual(sky.expected(formulas[index], time, rain, base), expected, index)

    def test_dry_clouds_preserve_weather_lighting(self):
        names = ("desert", "badlands", "eroded_badlands")
        plan = Mock(CLEAR_SKY_BIOMES=names, CLOUD_CODE_DRY="19 + g.rain")
        overlays = [("fog", 104, 104, None), ("cloud_rain", 100, 105, None)]
        data = {"attributes_modifiers": {
            "post_process": {"minecraft:visual/cloud_color": "withAlpha(v, 19 + g.rain)",
                             "minecraft:visual/fog_color": {"modifier": "multiply", "argument": "0x0044FF"}},
            "base": {"minecraft:visual/fog_start_distance": -50}}}
        files = {f"{overlay}/assets/minecraft/polytone/biome_modifiers/{name}.json": json.dumps(data)
                 for overlay, *_ in overlays for name in names}
        with patch.object(sky, "pack_plan", return_value=(plan, files, overlays)):
            doc, sources = sky.compile_tables("fixture")
        tables = doc["tables"]
        for table in ("sky", "cloud_rain"):
            for name in names:
                row = tables[table][f"minecraft:{name}"]
                self.assertEqual(sources[row["cloud_color"]], "withAlpha(v, 19)")
                self.assertEqual(sources[row["cloud_light"]], "withAlpha(v, 19 + g.rain)")
                self.assertEqual(doc["programs"][row["fog_start_distance"]], [-50.0])
        self.assertNotIn("cloud_light", tables["sky_plain_clouds"]["minecraft:desert"])
        self.assertEqual(len(sky.examples(tables, sources)), 216)

    def test_unknown_modifiers(self):
        for entry in ({"other": {}}, {"attributes_modifiers": {"base": {"unknown": 1}}},
                      {"attributes_modifiers": {"base": {"minecraft:visual/sky_color": 2}}},
                      {"attributes_modifiers": {"post_process": {"minecraft:visual/cloud_color": {}}}}):
            with self.subTest(entry=entry), self.assertRaises(SystemExit):
                sky.compile_biome("fixture", entry, Mock())
        self.assertEqual(sky.constant("#abc123"), ["#ABC123"])
        with self.assertRaises(SystemExit):
            sky.constant("#bad")

    def test_invalid_expressions(self):
        for text in ("v.real", "other.dayTime()", "g.dayTime(1)", "g.rain()", "abs(1)", "C(-1)",
                     "v[0]", "True", "min(1)", "clamp(0, 1, high=2)", "2 ** 4", "v.__class__",
                     "C(16777216)", "g.__dict__", "lambda: 5", "min(*v)", "1e999"):
            with self.subTest(text=text), self.assertRaises(ValueError):
                sky.steps(text)
            with self.subTest(text=text), self.assertRaises(ValueError):
                sky.expected(text, 0, 0, 0)
        with self.assertRaises(ValueError):
            sky.expected("v * 2", 0, 0, [1, 2, 3, 4])


class GeneratorInputs(unittest.TestCase):
    def test_git_missing(self):
        with patch("shutil.which", return_value=None), self.assertRaises(FileNotFoundError):
            tool_inputs.git_executable()

    def test_restores_process_state(self):
        argv, bytecode = sys.argv, sys.dont_write_bytecode
        with tempfile.TemporaryDirectory() as root:
            script = Path(root) / "tools" / "make_packs.py"
            script.parent.mkdir()
            script.write_text("def resource_plan(): return {}, []", encoding="utf-8")
            self.assertEqual(tool_inputs.pack_plan(root)[1:], ({}, []))
            script.write_text("raise RuntimeError('invalid plan')", encoding="utf-8")
            with self.assertRaises(RuntimeError):
                tool_inputs.pack_plan(root)
        self.assertIs(sys.argv, argv)
        self.assertEqual(sys.dont_write_bytecode, bytecode)

    def test_safe_paths_and_missing_particles(self):
        self.assertTrue(test_support.read_source("tools/test_review.py", "tools"))
        with self.assertRaises(ValueError):
            test_support.read_source("tools/../Build.java", "tools")
        with self.assertRaisesRegex(ValueError, "overworld_mist"):
            compare_haze_table.initializer({}, "overworld_mist")
        files = {"pack/custom_particles/a.json": '{"initializer": {"dy": 2}}'}
        self.assertEqual(compare_haze_table.initializer(files, "a"), {"dy": 2})

    def test_cloud_inputs(self):
        overlays = [("soft_clouds", 80, 104, None)]
        for path in ("core/other.fsh", "include/other.glsl", "other/fluffy_soft_edges.glsl"):
            files = {f"soft_clouds/assets/minecraft/shaders/{path}": "bad"}
            with patch.object(clouds, "pack_plan", return_value=(None, files, overlays)), self.assertRaises(ValueError):
                clouds.shaders("fixture", [])
        files = {"soft_clouds/assets/minecraft/shaders/core/rendertype_clouds.vsh": b"#moj_import <minecraft:fluffy_soft_edges.glsl>"}
        with patch.object(clouds, "pack_plan", return_value=(None, files, overlays)):
            self.assertEqual(clouds.shaders("fixture", [])["core/clouds_soft.vsh"],
                             "#include <atmosphere-tweaks:fluffy_soft_edges.glsl>\n")
            with self.assertRaises(SystemExit):
                clouds.shaders("fixture")

    def test_legacy_shader_equivalence(self):
        for name in ("dust", "haze", "rain_ring", "haze_ring", "sky_band", "end_veil"):
            for stage in ("vsh", "fsh"):
                if name == "haze_ring" and stage == "fsh":
                    continue  # uses the game's fragment shader
                file = Path("core", f"{name}.{stage}")
                original = (Path(legacy.SOURCE) / file).read_text(encoding="utf-8")
                with self.subTest(file=file):
                    self.assertEqual(legacy.old(original), (Path(legacy.TARGET) / file).read_text(encoding="utf-8"))

    def test_byte_texel_overrides(self):
        target = Path(legacy.BYTES)
        expected = {"include/byte_texels.glsl": legacy.BYTE_TEXELS}
        for path in (Path(legacy.TARGET) / "core").glob("*.vsh"):
            converted = legacy.byte_shader(path.read_text(encoding="utf-8"))
            if converted is not None:
                expected["core/" + path.name] = converted
        self.assertEqual(len(expected), 4)
        actual = {f.relative_to(target).as_posix(): f.read_text(encoding="utf-8") for f in target.rglob("*") if f.is_file()}
        self.assertEqual(expected, actual)

    def test_retile_preserves_all_faces(self):
        # A star away from the border of each parent tile belongs to exactly one child.
        stars = [(y * 512 + 100) << 10 | (x * 512 + 100) for y in range(2) for x in range(2)] * 6
        tiles = [1 << 24 | i for i in range(len(stars))]
        table = Mock()
        table.read_text.return_value = veil.emit("EV_TILE", tiles) + veil.emit("EV_STARS", stars)
        with patch.object(veil, "FILE", table), patch.object(sys, "argv", ["retile", "256"]), patch("builtins.print"):
            veil.main()
        result = table.write_text.call_args.args[0]
        children = veil.numbers(result, "EV_TILE")
        self.assertEqual(len(children), 6 * 4 * 4)
        self.assertEqual([entry for entry in children if entry >> 24], tiles)
        self.assertEqual(veil.numbers(result, "EV_STARS"), stars)

    def test_tile_edges_and_order(self):
        def star(x, y):
            return y << 10 | x

        stars = [star(12, 12), star(35, 29), star(31, 31), star(60, 60), star(12, 12)]
        entry = (3 << 24) | 1
        self.assertEqual(veil.tile_stars(entry, stars, 32, 0, 0), stars[1:3])
        self.assertEqual(veil.tile_stars(entry, stars, 32, 1, 1), stars[1:4])
        self.assertEqual(veil.tile_stars(entry, stars, 32, 0, 2), [])
        self.assertEqual(veil.numbers(veil.emit("EV_TILE", stars), "EV_TILE"), stars + [0, 0, 0])

    def test_invalid_tiles_never_write(self):
        for tiles in ([], [0] * 5, [1 << 24] * 24):
            with patch.object(sys, "argv", ["retile", "32"]), patch.object(veil, "numbers", side_effect=[tiles, []]), \
                    patch.object(Path, "write_text") as write, self.assertRaises(ValueError):
                veil.main()
            write.assert_not_called()


class DrawingChecks(unittest.TestCase):
    def test_buffers_live_through_draw(self):
        ctx = Mock()
        buffers = [Mock(), Mock()]
        ctx.buffer.side_effect = buffers
        program = {"first": Mock(), "last": Mock()}
        with self.assertRaisesRegex(RuntimeError, "draw"), test_support.uniform_blocks(
                ctx, program, {"first": b"a", "absent": b"b", "last": b"c"}, optional=True, first=1):
            self.assertEqual(program["last"].binding, 3)
            for buffer in buffers:
                buffer.release.assert_not_called()
            raise RuntimeError("draw")
        for buffer in buffers:
            buffer.release.assert_called_once_with()

    def test_failed_setup(self):
        ctx = Mock()
        with self.assertRaises(KeyError), test_support.uniform_blocks(ctx, {}, {"missing": b""}):
            self.fail("unexpected draw")
        ctx.buffer.return_value.release.assert_called_once_with()

    def test_failure_is_sticky(self):
        with self.assertRaises(AssertionError):
            test_support.require(False, "rejected")
        with patch("builtins.print"):
            checks = test_support.Checks()
            checks.check("first", False)
            checks.check("second", True)
            self.assertEqual(checks.count, 2)
            with self.assertRaises(SystemExit):
                checks.finish()
