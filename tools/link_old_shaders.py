"""Compiles and links shader pairs with an OpenGL 3.3 driver, as Minecraft 26.2 and older do.

python3 tools/link_old_shaders.py <folder>   (PYOPENGL_PLATFORM=egl for a computer without a screen)

The folder is filled by the test programs with -Dshaders.out=<folder>: every pipeline's two shaders as the game hands them
to the driver, with includes and defines put in.
"""
import glob, os, sys

import moderngl

context = moderngl.create_standalone_context(require=330, backend="egl")
pairs = sorted(glob.glob(os.path.join(sys.argv[1], "*.vert")))
wrong = 0
for path in pairs:
    name = os.path.basename(path)[:-5]
    with open(path, encoding="utf-8") as v, open(path[:-5] + ".frag", encoding="utf-8") as f:
        try:
            program = context.program(vertex_shader=v.read(), fragment_shader=f.read())
            print("ok    " + name + ": " + ", ".join(sorted(program)))
        except moderngl.Error as e:
            wrong += 1
            print("WRONG " + name + "\n" + str(e))
print(len(pairs), "pairs,", wrong, "wrong;", context.info["GL_RENDERER"])
sys.exit(1 if wrong or not pairs else 0)
