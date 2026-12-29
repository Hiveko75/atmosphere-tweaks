"""Inputs shared by the offline generators and comparisons."""
import importlib.util
from pathlib import Path
import shutil
import sys


def git_executable():
    executable = shutil.which("git")
    if executable is None:
        raise FileNotFoundError("Git is required")
    return str(Path(executable).absolute())


def pack_plan(root):
    """Use only a trusted checkout. Its Python build plan runs in this process."""
    source = Path(root) / "tools" / "make_packs.py"
    spec = importlib.util.spec_from_file_location("make_packs", source)
    module = importlib.util.module_from_spec(spec)
    argv, bytecode = sys.argv, sys.dont_write_bytecode
    try:
        sys.argv = argv[:1]
        sys.dont_write_bytecode = True
        spec.loader.exec_module(module)
        files, overlays = module.resource_plan()
        return module, files, overlays
    finally:
        sys.argv = argv
        sys.dont_write_bytecode = bytecode
