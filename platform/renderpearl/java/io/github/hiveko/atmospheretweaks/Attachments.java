package io.github.hiveko.atmospheretweaks;

import java.util.List;
import java.util.Objects;

/** RenderPearl colour slots are ordered and may include unused (null) targets. */
final class Attachments {
    private Attachments() {}

    static boolean match(List<?> first, List<?> second) {
        if (first.size() != second.size()) return false;
        for (int i = 0; i < first.size(); i++) {
            if (!Objects.equals(first.get(i), second.get(i))) return false;
        }
        return true;
    }
}
