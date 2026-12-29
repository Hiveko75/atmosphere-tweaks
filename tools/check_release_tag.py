"""Check the exact remote tag, including annotated tags, before building or publishing."""
import re
import subprocess
import sys
from tool_inputs import git_executable


def check(tag, commit, version=None):
    """A tag on another commit is refused. With version, the one being replaced, only that version's tag may move."""
    if not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9._+/-]*", tag):
        raise ValueError("Invalid release tag")
    ref = "refs/tags/" + tag
    git = git_executable()
    subprocess.run([git, "check-ref-format", ref], check=True)
    peeled = ref + "^{}"
    output = subprocess.check_output([git, "ls-remote", "origin", ref, peeled], text=True)
    refs = {name: sha for sha, name in (line.split() for line in output.splitlines())}
    if not refs:
        return
    current = refs.get(peeled, refs.get(ref))
    if ref in refs and current == commit:
        return
    if ref not in refs or version is None:
        raise ValueError(f"Tag {tag} does not resolve to the build commit {commit}")
    if tag != version:
        raise ValueError(f"Tag {tag} is not the current version {version} and stays on {current}")
    print(f"Replacing {tag}: its tag moves from {current} to {commit}")


if __name__ == "__main__":
    check(*sys.argv[1:])
