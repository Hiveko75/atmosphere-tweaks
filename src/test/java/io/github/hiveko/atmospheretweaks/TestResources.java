package io.github.hiveko.atmospheretweaks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Follow gradle/port.gradle precedence for checks run from the source tree. Explicit staged roots win. */
// skipcq: JAVA-W1088
final class TestResources {
    private TestResources() {}

    static Path resolve(Path root, String path, String version) throws IOException {
        if (root.equals(Path.of("src/main/resources"))) {
            Properties port = new Properties();
            try (var reader = Files.newBufferedReader(Path.of("versions", version + ".properties"))) {
                port.load(reader);
            }
            String[] folders = port.getProperty("folders").split(" ");
            for (int i = folders.length - 1; i >= 0; i--) {
                Path file = Path.of("platform", folders[i], "resources").resolve(path);
                if (Files.isRegularFile(file)) return file;
            }
        }
        return root.resolve(path);
    }
}
