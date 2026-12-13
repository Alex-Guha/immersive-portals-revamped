/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.access;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * What opens an access rule ({@link IPAccessRule}): an advancement or an entity tag of the player, a world flag
 * ({@link IPAccessFlags}), or {@code all}/{@code any}/{@code not} of those. With no player (a mob judged by the world
 * alone), player requirements count as not met.
 */
sealed interface IPAccessRequirement {
    /** Adds the names of the world flags {@code requirement} reads to {@code out} (for the flag commands' suggestions). */
    static void flags(@Nullable final IPAccessRequirement requirement, final Set<String> out) {
        switch (requirement) {
            case null -> {
            }
            case Flag flag -> out.add(flag.name());
            case All all -> all.parts().forEach(part -> flags(part, out));
            case Any any -> any.parts().forEach(part -> flags(part, out));
            case Not not -> flags(not.part(), out);
            default -> {
            }
        }
    }

    /** Whether it holds for {@code player} (null: the world alone). */
    boolean test(@Nullable ServerPlayer player, MinecraftServer server);

    /** For {@code access check}: what is missing, or null when it holds. */
    @Nullable
    String missing(@Nullable ServerPlayer player, MinecraftServer server);

    /**
     * For the access commands: the requirement as a pack developer wrote it, such as
     * {@code advancement minecraft:story/enter_the_nether}.
     */
    String describe();

    /** {@code parts} described, joined for {@code all} and {@code any}. */
    private static String describe(final List<IPAccessRequirement> parts) {
        final List<String> described = new ArrayList<>(parts.size());
        for (final IPAccessRequirement part : parts) {
            described.add(part.describe());
        }
        return "(" + String.join(", ", described) + ")";
    }

    record Advancement(ResourceLocation id) implements IPAccessRequirement {
        @Override
        public boolean test(@Nullable final ServerPlayer player, final MinecraftServer server) {
            if (player == null) {
                return false;
            }
            final AdvancementHolder advancement = server.getAdvancements().get(this.id);
            return advancement != null && player.getAdvancements().getOrStartProgress(advancement).isDone();
        }

        @Override
        public String missing(@Nullable final ServerPlayer player, final MinecraftServer server) {
            if (this.test(player, server)) {
                return null;
            }
            return server.getAdvancements().get(this.id) == null ? this.describe() + " (no such advancement loaded)" : this.describe();
        }

        @Override
        public String describe() {
            return "advancement " + this.id;
        }
    }

    record Tag(String name) implements IPAccessRequirement {
        @Override
        public boolean test(@Nullable final ServerPlayer player, final MinecraftServer server) {
            return player != null && player.getTags().contains(this.name);
        }

        @Override
        public String missing(@Nullable final ServerPlayer player, final MinecraftServer server) {
            return this.test(player, server) ? null : this.describe();
        }

        @Override
        public String describe() {
            return "tag " + this.name;
        }
    }

    record Flag(String name) implements IPAccessRequirement {
        @Override
        public boolean test(@Nullable final ServerPlayer player, final MinecraftServer server) {
            return IPAccessFlags.get(server).isSet(this.name);
        }

        @Override
        public String missing(@Nullable final ServerPlayer player, final MinecraftServer server) {
            return this.test(player, server) ? null : this.describe();
        }

        @Override
        public String describe() {
            return "flag " + this.name;
        }
    }

    record All(List<IPAccessRequirement> parts) implements IPAccessRequirement {
        @Override
        public boolean test(@Nullable final ServerPlayer player, final MinecraftServer server) {
            for (final IPAccessRequirement part : this.parts) {
                if (!part.test(player, server)) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public String missing(@Nullable final ServerPlayer player, final MinecraftServer server) {
            final List<String> missing = new ArrayList<>();
            for (final IPAccessRequirement part : this.parts) {
                final String m = part.missing(player, server);
                if (m != null) {
                    missing.add(m);
                }
            }
            return missing.isEmpty() ? null : String.join(" and ", missing);
        }

        @Override
        public String describe() {
            return "all of " + IPAccessRequirement.describe(this.parts);
        }
    }

    record Any(List<IPAccessRequirement> parts) implements IPAccessRequirement {
        @Override
        public boolean test(@Nullable final ServerPlayer player, final MinecraftServer server) {
            for (final IPAccessRequirement part : this.parts) {
                if (part.test(player, server)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public String missing(@Nullable final ServerPlayer player, final MinecraftServer server) {
            if (this.test(player, server)) {
                return null;
            }
            final List<String> missing = new ArrayList<>();
            for (final IPAccessRequirement part : this.parts) {
                missing.add(part.missing(player, server));
            }
            return "one of (" + String.join(", ", missing) + ")";
        }

        @Override
        public String describe() {
            return "one of " + IPAccessRequirement.describe(this.parts);
        }
    }

    record Not(IPAccessRequirement part) implements IPAccessRequirement {
        @Override
        public boolean test(@Nullable final ServerPlayer player, final MinecraftServer server) {
            return !this.part.test(player, server);
        }

        @Override
        public String missing(@Nullable final ServerPlayer player, final MinecraftServer server) {
            return this.test(player, server) ? null : this.describe();
        }

        @Override
        public String describe() {
            return "not " + this.part.describe();
        }
    }

    /** Parses one requirement object. */
    static IPAccessRequirement parse(final JsonElement json) {
        if (!json.isJsonObject()) {
            throw new IllegalArgumentException("a requirement must be an object, got " + json);
        }
        final JsonObject object = json.getAsJsonObject();
        if (object.size() != 1) {
            throw new IllegalArgumentException("a requirement has exactly one key (advancement, tag, flag, all, any, not): " + object);
        }
        final String key = object.keySet().iterator().next();
        final JsonElement value = object.get(key);
        return switch (key) {
            case "advancement" -> new Advancement(ResourceLocation.parse(IPAccessRule.string(value, key)));
            case "tag" -> new Tag(IPAccessRule.string(value, key));
            case "flag" -> new Flag(IPAccessRule.string(value, key));
            case "all" -> new All(parseList(value));
            case "any" -> new Any(parseList(value));
            case "not" -> new Not(parse(value));
            default -> throw new IllegalArgumentException("unknown requirement \"" + key + "\" (advancement, tag, flag, all, any, not)");
        };
    }

    private static List<IPAccessRequirement> parseList(final JsonElement value) {
        if (!value.isJsonArray()) {
            throw new IllegalArgumentException("all/any take a list: " + value);
        }
        final JsonArray array = value.getAsJsonArray();
        final List<IPAccessRequirement> parts = new ArrayList<>(array.size());
        for (final JsonElement element : array) {
            parts.add(parse(element));
        }
        return List.copyOf(parts);
    }
}
