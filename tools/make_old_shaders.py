"""Makes the mod's shaders for Minecraft 26.2 and older from the ones in src/main.

Run from this repository's folder: python3 tools/make_old_shaders.py <path to the pack's repository at edcde6b>

Those versions read an older form of the same language: #moj_import in place of #include, no numbered places for what one
shader hands to the next, gl_VertexID and gl_InstanceID in place of the names Vulkan uses. Nothing else changes. The cloud
shaders come from the pack's own files for these versions (make_cloud_shaders.py). The files go to
platform/blaze3d/resources and take the place of the ones in src/main.
"""
import importlib.util, os, re, sys

SOURCE = "src/main/resources/assets/atmosphere-tweaks/shaders"
TARGET = "platform/blaze3d/resources/assets/atmosphere-tweaks/shaders"


def old(text):
    text = text.replace("#extension GL_ARB_separate_shader_objects : require\n", "")
    text = text.replace("#include <", "#moj_import <")
    text = re.sub(r"layout\(location = \d+\) ", "", text)
    return re.sub(r"\bgl_VertexIndex\b", "gl_VertexID", re.sub(r"\bgl_InstanceIndex\b", "gl_InstanceID", text))


def main():
    spec = importlib.util.spec_from_file_location("clouds", os.path.join(os.path.dirname(os.path.abspath(__file__)), "make_cloud_shaders.py"))
    clouds = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(clouds)
    own = clouds.shaders(sys.argv[1], form=88)
    count = 0
    for folder in ("core", "include"):
        os.makedirs(os.path.join(TARGET, folder), exist_ok=True)
        for file in sorted(os.listdir(os.path.join(SOURCE, folder))):
            with open(os.path.join(SOURCE, folder, file), encoding="utf-8") as f:
                text = f.read()
            text = old(own.get(folder + "/" + file, text))
            assert "gl_VertexIndex" not in text and "#include" not in text and "layout(location" not in text, file
            with open(os.path.join(TARGET, folder, file), "w", encoding="utf-8", newline="\n") as f:
                f.write(text)
            count += 1
    print(count, "shader files for 26.2 and older")


if __name__ == "__main__":
    main()
