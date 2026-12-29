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
# 26.1.2 and older know buffers of texels only with four bytes a texel: the shaders that read the mod's put four together.
BYTES = "platform/before26.2/resources/assets/atmosphere-tweaks/shaders"
BYTE_TEXELS = """// Four texels of four bytes each as the four 32-bit numbers they were written from (the graphics card hands every byte
// over as a share of 255).
uint atmosphereNumber(samplerBuffer data, int index) {
    uvec4 part = uvec4(texelFetch(data, index) * 255.0 + 0.5);
    return part.x | part.y << 8 | part.z << 16 | part.w << 24;
}

uvec4 atmosphereTexel(samplerBuffer data, int index) {
    return uvec4(atmosphereNumber(data, index * 4), atmosphereNumber(data, index * 4 + 1),
        atmosphereNumber(data, index * 4 + 2), atmosphereNumber(data, index * 4 + 3));
}
"""


def old(text):
    text = text.replace("#extension GL_ARB_separate_shader_objects : require\n", "")
    text = text.replace("#include <", "#moj_import <")
    text = re.sub(r"layout\(location = \d+\) ", "", text)
    return re.sub(r"\bgl_VertexIndex\b", "gl_VertexID", re.sub(r"\bgl_InstanceIndex\b", "gl_InstanceID", text))


def byte_shader(text):
    buffer = re.search(r"uniform usamplerBuffer (\w+);", text)
    if not buffer:
        return None
    text = text.replace(buffer[0], "#moj_import <atmosphere-tweaks:byte_texels.glsl>\nuniform samplerBuffer " + buffer[1] + ";")
    return text.replace("texelFetch(" + buffer[1] + ",", "atmosphereTexel(" + buffer[1] + ",")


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
            if any(token in text for token in ("gl_VertexIndex", "#include", "layout(location")):
                raise ValueError(f"Unconverted shader syntax in {file}")
            with open(os.path.join(TARGET, folder, file), "w", encoding="utf-8", newline="\n") as f:
                f.write(text)
            count += 1
            text = byte_shader(text)
            if text is not None:
                os.makedirs(os.path.join(BYTES, folder), exist_ok=True)
                with open(os.path.join(BYTES, folder, file), "w", encoding="utf-8", newline="\n") as f:
                    f.write(text)
    os.makedirs(os.path.join(BYTES, "include"), exist_ok=True)
    with open(os.path.join(BYTES, "include/byte_texels.glsl"), "w", encoding="utf-8", newline="\n") as f:
        f.write(BYTE_TEXELS)
    print(count, "shader files for 26.2 and older")


if __name__ == "__main__":
    main()
