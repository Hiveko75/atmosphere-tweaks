"""Exercise the actual scanner configuration and inventory checks without network access."""
import importlib.util
import io
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch


spec = importlib.util.spec_from_file_location("analysis", ".github/sonar/analysis.py")
analysis = importlib.util.module_from_spec(spec)
spec.loader.exec_module(analysis)


class AnalysisTests(unittest.TestCase):
    def setUp(self):
        self.enterContext(patch("sys.stdout", new_callable=io.StringIO))
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.out = Path(directory.name)
        self.enterContext(patch.object(analysis, "OUTPUT", self.out))
        self.enterContext(patch.dict(os.environ, GITHUB_SHA="HEAD", GITHUB_STEP_SUMMARY=str(self.out / "summary"),
                                     JAVA_HOME_21_X64="/jdk21", JAVA_HOME_25_X64="/jdk25"))
        self.previous = {"key": "old", "revision": "before"}
        self.current = {"key": "current", "revision": "HEAD"}
        (self.out / "previous").write_text("old")

    def test_scopes_and_isolation(self):
        for path in Path("versions").glob("*.properties"):
            folder = self.out / path.stem
            folder.mkdir()
            (folder / "libraries").write_text(f"/{path.stem}.jar")
            (folder / "test-libraries").write_text("/mockito.jar")
        # Capture generated properties without overwriting a developer's settings.
        files = "tools/test_analysis.py\0tools/check_release_tag.py\0Build.java\0"
        self.enterContext(patch.object(analysis.subprocess, "check_output", return_value=files))
        with patch.object(analysis, "latest", return_value=self.previous), patch.object(Path, "write_text") as write:
            analysis.configure()
        settings = dict(line.split("=", 1) for line in write.call_args_list[0].args[0].splitlines())
        self.assertIn("tools/test_analysis.py", settings["sonar.tests"].split(","))
        self.assertIn("tools/check_release_tag.py", settings["sonar.sources"].split(","))
        self.assertFalse(set(settings["sonar.tests"].split(",")) & set(settings["sonar.sources"].split(",")))
        for module, version in (("src", "26.4"), ("before26_2", "26.1.2"), ("blaze3d", "26.2"),
                                ("mc1_21_1", "1.21.1"), ("mc1_21_11", "1.21.11"), ("mc26_3", "26.3")):
            prefix = module + ".sonar."
            self.assertEqual(settings[prefix + "java.jdkHome"], "/jdk21" if version.startswith("1.") else "/jdk25")
            self.assertEqual(settings[prefix + "java.libraries"], f"/{version}.jar")
            self.assertEqual(Path(settings[prefix + "coverage.jacoco.xmlReportPaths"]), self.out / version / "jacoco.xml")
            if prefix + "tests" in settings:
                self.assertIn(settings[prefix + "java.binaries"], settings[prefix + "java.test.binaries"].split(","))

    def test_paginated_inventory(self):
        def page(path, language, kind):
            return {"paging": {"total": 501}, "components": [{"path": path, "language": language, "qualifier": kind}]}
        with patch.object(analysis, "api", side_effect=[page("Build.java", "java", "FIL"),
                                                       page("tools/test_x.py", "py", "UTS")]) as api:
            self.assertEqual(analysis.inventory(), [("java", "Build.java", "FIL"), ("py", "tools/test_x.py", "UTS")])
            self.assertEqual(api.call_args.kwargs["p"], 2)

    def test_revision_and_classification(self):
        files = ["src/test/Test.java", "tools/check_release_tag.py", "tools/test_x.py"]
        rows = [("java", files[0], "UTS"), ("py", files[1], "FIL"), ("py", files[2], "UTS")]
        self.enterContext(patch.object(analysis, "tracked_files", return_value=files))
        self.enterContext(patch.object(analysis.time, "sleep"))
        with patch.object(analysis, "inventory", return_value=rows), patch.object(
                analysis, "latest", side_effect=[self.previous, self.current, self.current]):
            analysis.verify()
        self.assertIn("2 Python files", (self.out / "summary").read_text())
        with patch.object(analysis, "latest", return_value=self.previous), self.assertRaisesRegex(SystemExit, "No new"):
            analysis.verify()
        with patch.object(analysis, "latest", side_effect=[self.current, self.previous]), patch.object(
                analysis, "inventory", return_value=rows), self.assertRaisesRegex(SystemExit, "changed"):
            analysis.verify()
        for wrong in (rows[:-1], rows + rows[:1], rows[:-1] + [("py", files[2], "FIL")]):
            with patch.object(analysis, "latest", return_value=self.current), patch.object(
                    analysis, "inventory", return_value=wrong), self.assertRaisesRegex(SystemExit, "mismatch"):
                analysis.verify()

    def test_api(self):
        with patch.object(analysis, "urlopen", return_value=io.BytesIO(b'{"analyses":[{"key":"a"}]}')) as get:
            self.assertEqual(analysis.latest()["key"], "a")
            self.assertIn(analysis.PROJECT, get.call_args.args[0])
        with patch.object(analysis, "urlopen", side_effect=TimeoutError), self.assertRaises(TimeoutError):
            analysis.latest()
