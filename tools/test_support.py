"""Shared checks for offline scripts, including runs with Python optimization enabled."""
from contextlib import contextmanager, ExitStack
from pathlib import Path


def require(condition, detail):
    if not condition:
        raise AssertionError(detail)


def read_source(path, *roots):
    source = Path(path).resolve()
    if not any(source.is_relative_to(Path(root).resolve()) for root in roots):
        raise ValueError(f"Outside the permitted source directories: {source}")
    return source.read_text(encoding="utf-8")


@contextmanager
def uniform_blocks(ctx, program, data, *, optional=False, first=0):
    """Keep every buffer alive through the draw. Release partial bindings on failure too."""
    with ExitStack() as stack:
        for point, (name, content) in enumerate(data.items(), first):
            if optional and name not in program:
                continue
            buffer = ctx.buffer(content)
            stack.callback(buffer.release)
            program[name].binding = point
            buffer.bind_to_uniform_block(point)
        yield


class Checks:
    def __init__(self):
        self.passed = True
        self.count = 0

    def check(self, name, passed, info=""):
        self.passed &= bool(passed)
        self.count += 1
        print(("pass " if passed else "FAIL ") + name, info)

    def finish(self):
        print("ALL PASS" if self.passed else "SOME FAILED", self.count, "checks")
        if not self.passed:
            raise SystemExit(1)
