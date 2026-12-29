"""Offline regression checks. Run from the repository root with python -m unittest discover -s tools."""
from pathlib import Path
import subprocess
import sys
import unittest
from unittest.mock import patch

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

    def test_invalid_input_never_reaches_remote(self):
        with patch("subprocess.check_output") as query:
            for tag in ("", "-option", "v1\nv2", 'v1"', "v1;v2", "a..b", "v1.lock", "v1/", "$(bad)"):
                with self.assertRaises((ValueError, subprocess.CalledProcessError)):
                    check_release_tag.check(tag, self.commit)
            query.assert_not_called()

    def test_workflow(self):
        workflow = Path(".github/workflows/release.yml").read_text(encoding="utf-8")
        self.assertNotIn("--cleanup-tag", workflow)
        self.assertEqual(workflow.count("tools/check_release_tag.py"), 2)
        for line in workflow.splitlines():
            if "inputs.tag" in line:
                self.assertTrue(line.strip().startswith("REQUESTED_TAG:"))


class ShaderTools(unittest.TestCase):
    def test_offsets_follow_java(self):
        text = Path("src/main/java/io/github/hiveko/atmospheretweaks/Haze.java").read_text(encoding="utf-8")
        self.assertEqual(compare_haze_table.java_lifts(text)["END"], 2.5)
        self.assertEqual(compare_haze_table.java_lifts(text.replace("END ? 2.5", "END ? 3.5"))["END"], 3.5)
        with self.assertRaises(ValueError):
            compare_haze_table.java_lifts("")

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
