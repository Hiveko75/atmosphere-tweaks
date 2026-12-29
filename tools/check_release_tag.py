"""Check the exact remote tag, including annotated tags, before building or publishing."""
import re
import subprocess
import sys
from tool_inputs import git_executable


def check(tag, commit):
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
    if ref not in refs or refs.get(peeled, refs[ref]) != commit:
        raise ValueError(f"Tag {tag} does not resolve to the build commit {commit}")


if __name__ == "__main__":
    check(*sys.argv[1:])
