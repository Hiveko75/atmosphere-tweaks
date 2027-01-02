package io.github.hiveko.atmospheretweaks.gl;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL31C;

import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Two shaders and the state they are drawn with. Compiled when it is first drawn with. */
public final class RenderPipeline {
    /**
     * How the drawn colour is put onto what is there: the game's names for it, and SCREEN, picture * (1 - colour) +
     * colour, which leaves the picture's alpha as it is.
     */
    public enum Blend { NONE, TRANSLUCENT, LIGHTNING, SCREEN }

    /** Where the blocks of values are bound, above the places other mods use. */
    private static final int FIRST_BLOCK = 16;
    private static final Pattern IMPORT = Pattern.compile("(?m)^#moj_import <([a-z0-9_.-]+):([^>]+)>[ \t]*$");
    private static final List<RenderPipeline> COMPILED = new ArrayList<>();

    /** The text of a file in the shaders folder, from the game's resource packs; the checks have none of those. */
    private static Function<ResourceLocation, String> files = id -> read("shaders/", id);

    /** Swap only between shader loads on the render thread. Return the loader to restore after a test. */
    public static Function<ResourceLocation, String> swapLoader(Function<ResourceLocation, String> loader) {
        var previous = files;
        files = java.util.Objects.requireNonNull(loader);
        return previous;
    }

    private final ResourceLocation location, vertexShader, fragmentShader;
    private final Set<String> defines;
    final VertexFormat format;
    final Blend blend;
    /** Tested against the depth of the world (never written to it), or drawn over everything as the sky is. */
    final boolean depthTest;

    int program;
    final Map<String, Integer> blocks = new HashMap<>(), samplers = new HashMap<>();
    private String failure;

    public RenderPipeline(ResourceLocation location, ResourceLocation vertexShader, ResourceLocation fragmentShader,
                          Set<String> defines, VertexFormat format, Blend blend, boolean depthTest) {
        this.location = location;
        this.vertexShader = vertexShader;
        this.fragmentShader = fragmentShader;
        this.defines = defines;
        this.format = format;
        this.blend = blend;
        this.depthTest = depthTest;
    }

    public ResourceLocation getLocation() {
        return location;
    }

    public ResourceLocation getVertexShader() {
        return vertexShader;
    }

    public ResourceLocation getFragmentShader() {
        return fragmentShader;
    }

    /** The shaders may have changed: they are compiled again when they are next used. */
    public static void forgetAll() {
        for (RenderPipeline pipeline : COMPILED) {
            if (pipeline.program != 0) GL20C.glDeleteProgram(pipeline.program);
            pipeline.program = 0;
            pipeline.failure = null;
            pipeline.blocks.clear();
            pipeline.samplers.clear();
        }
        COMPILED.clear();
    }

    /** Compiles and links if that has not been done yet; an error says what the driver said. */
    public RenderPipeline ready() {
        if (failure != null) throw new IllegalStateException(failure);
        if (program == 0) {
            COMPILED.add(this);
            try {
                link(files);
            } catch (RuntimeException e) {
                failure = "The shaders of " + location + " do not work here: " + e.getMessage();
                throw new IllegalStateException(failure, e);
            }
        }
        return this;
    }

    private static String read(String folder, ResourceLocation id) {
        ResourceLocation file = id.withPrefix(folder);
        try (Reader in = Minecraft.getInstance().getResourceManager().getResourceOrThrow(file).openAsReader()) {
            StringWriter text = new StringWriter();
            in.transferTo(text);
            return text.toString();
        } catch (IOException e) {
            throw new IllegalStateException("no " + file, e);
        }
    }

    /** One of the two shaders as the driver gets it. files: the text of a file in the shaders folder. */
    public String source(boolean vertex, Function<ResourceLocation, String> files) {
        ResourceLocation id = vertex ? vertexShader : fragmentShader;
        String text = included(files.apply(id.withSuffix(vertex ? ".vsh" : ".fsh")), files, new HashSet<>());
        StringBuilder more = new StringBuilder();
        for (String define : defines) more.append("#define ").append(define).append(" 1\n");
        int line = text.indexOf('\n', text.indexOf("#version")) + 1;
        return text.substring(0, line) + more + text.substring(line);
    }

    /** Puts the included files in, each once. The game's own are written out under the mod's name: 1.21.1 has others. */
    private static String included(String text, Function<ResourceLocation, String> files, Set<String> once) {
        Matcher found = IMPORT.matcher(text);
        StringBuilder out = new StringBuilder();
        while (found.find()) {
            boolean game = found.group(1).equals("minecraft");
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(game ? "atmosphere-tweaks" : found.group(1), "include/" + (game ? "game/" : "") + found.group(2));
            String part = once.add(id.toString()) ? included(files.apply(id), files, once).replaceFirst("(?m)^#version .*$", "") : "";
            found.appendReplacement(out, Matcher.quoteReplacement(part));
        }
        return found.appendTail(out).toString();
    }

    private void link(Function<ResourceLocation, String> files) {
        int linked = GL20C.glCreateProgram();
        int vertex = 0, fragment = 0;
        try {
            vertex = compile(GL20C.GL_VERTEX_SHADER, source(true, files));
            fragment = compile(GL20C.GL_FRAGMENT_SHADER, source(false, files));
            GL20C.glAttachShader(linked, vertex);
            GL20C.glAttachShader(linked, fragment);
            int place = 0;
            for (String name : format.getElementAttributeNames()) GL20C.glBindAttribLocation(linked, place++, name);
            GL20C.glLinkProgram(linked);
            GL20C.glDetachShader(linked, vertex);
            GL20C.glDetachShader(linked, fragment);
            if (GL20C.glGetProgrami(linked, GL20C.GL_LINK_STATUS) == 0) {
                throw new IllegalStateException(GL20C.glGetProgramInfoLog(linked));
            }
            int count = GL20C.glGetProgrami(linked, GL31C.GL_ACTIVE_UNIFORM_BLOCKS);
            for (int i = 0; i < count; i++) {
                GL31C.glUniformBlockBinding(linked, i, FIRST_BLOCK + i);
                blocks.put(GL31C.glGetActiveUniformBlockName(linked, i), FIRST_BLOCK + i);
            }
            program = linked;
        } finally {
            if (vertex != 0) GL20C.glDeleteShader(vertex);
            if (fragment != 0) GL20C.glDeleteShader(fragment);
            if (program != linked) {
                blocks.clear();
                GL20C.glDeleteProgram(linked);
            }
        }
    }

    private static int compile(int kind, String text) {
        int shader = GL20C.glCreateShader(kind);
        try {
            GlStateManager.glShaderSource(shader, List.of(text));
            GL20C.glCompileShader(shader);
            if (GL20C.glGetShaderi(shader, GL20C.GL_COMPILE_STATUS) == 0) {
                throw new IllegalStateException(GL20C.glGetShaderInfoLog(shader));
            }
            return shader;
        } catch (RuntimeException | Error failure) {
            GL20C.glDeleteShader(shader);
            throw failure;
        }
    }

    /** Where the shader has this sampler, or -1. */
    int sampler(String name) {
        return samplers.computeIfAbsent(name, n -> GL20C.glGetUniformLocation(program, n));
    }
}
