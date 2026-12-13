/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.access;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import iprevamped.api.PortalAccessTarget;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;

/**
 * One access rule file, {@code data/<ns>/immersive_portals_revamped/access/<name>.json}: a target (a dimension, a
 * dimension stack's floor or ceiling, or a portal generation), the gates it closes ({@code enter}, {@code create}), the
 * requirement that opens it, who it applies to, the message, and whether creative and spectator players pass.
 */
record IPAccessRule(ResourceLocation id, Kind kind, @Nullable ResourceKey<Level> dimension, boolean floor,
                    @Nullable String generation, boolean gatesEnter, boolean gatesCreate,
                    @Nullable IPAccessRequirement unlock, boolean allEntities, @Nullable Component message, boolean bypassCreative) {
    enum Kind {
        DIMENSION, STACK_SIDE, GENERATION
    }

    /**
     * @param source the dimension the entity is in
     * @return whether this rule is about {@code target} for an entity in {@code source}
     */
    boolean matches(final PortalAccessTarget target, final ResourceKey<Level> source, final MinecraftServer server) {
        return switch (this.kind) {
            // never inside its own dimension
            case DIMENSION -> target.destination().equals(this.dimension) && !source.equals(this.dimension);
            case GENERATION -> !target.isAnyPortal() && this.generation.equals(target.portalTag());
            case STACK_SIDE -> !target.isAnyPortal() && target.isStackSide() && this.joins(source, target.destination(), server);
        };
    }

    /** Whether this rule's stack side joins {@code a} and {@code b}, either way round. */
    private boolean joins(final ResourceKey<Level> a, final ResourceKey<Level> b, final MinecraftServer server) {
        final ResourceKey<Level> other = this.otherSide(server);
        return other != null && (a.equals(this.dimension) && b.equals(other) || b.equals(this.dimension) && a.equals(other));
    }

    /** @return the dimension this rule's floor or ceiling leads to, or null when that side is not connected */
    @Nullable
    ResourceKey<Level> otherSide(final MinecraftServer server) {
        final ServerLevel level = server.getLevel(this.dimension);
        if (level == null) {
            return null;
        }
        final Portal connector = VerticalConnectingPortal.getConnectingPortal(level,
                this.floor ? VerticalConnectingPortal.ConnectorType.floor : VerticalConnectingPortal.ConnectorType.ceil);
        return connector == null ? null : connector.getDestDim();
    }

    String describeTarget() {
        return switch (this.kind) {
            case DIMENSION -> "dimension " + this.dimension.location();
            case STACK_SIDE -> (this.floor ? "floor" : "ceiling") + " of " + this.dimension.location();
            case GENERATION -> "portals of generation " + this.generation;
        };
    }

    static IPAccessRule parse(final ResourceLocation id, final JsonElement json, final RegistryAccess registries) {
        if (!json.isJsonObject()) {
            throw new IllegalArgumentException("a rule must be an object");
        }
        final JsonObject object = json.getAsJsonObject();
        final JsonObject target = requiredObject(object, "target");
        if (target.size() != 1) {
            throw new IllegalArgumentException("\"target\" needs exactly one of dimension, stack_side, generation");
        }
        Kind kind;
        ResourceKey<Level> dimension = null;
        boolean floor = false;
        String generation = null;
        if (target.has("dimension")) {
            kind = Kind.DIMENSION;
            dimension = dimension(requiredString(target, "dimension"));
        } else if (target.has("stack_side")) {
            kind = Kind.STACK_SIDE;
            final JsonObject side = requiredObject(target, "stack_side");
            dimension = dimension(requiredString(side, "dimension"));
            final String which = requiredString(side, "side");
            if (!which.equals("floor") && !which.equals("ceiling")) {
                throw new IllegalArgumentException("stack_side.side is floor or ceiling, not " + which);
            }
            floor = which.equals("floor");
        } else if (target.has("generation")) {
            kind = Kind.GENERATION;
            generation = ResourceLocation.parse(requiredString(target, "generation")).toString();
        } else {
            throw new IllegalArgumentException("unknown target " + target.keySet() + " (dimension, stack_side, generation)");
        }
        boolean enter = true;
        boolean create = kind != Kind.STACK_SIDE;
        if (object.has("gates")) {
            enter = false;
            create = false;
            final JsonElement gates = object.get("gates");
            if (!gates.isJsonArray()) {
                throw new IllegalArgumentException("\"gates\" must be a list (enter, create), not " + gates);
            }
            for (final JsonElement gate : gates.getAsJsonArray()) {
                switch (string(gate, "gates")) {
                    case "enter" -> enter = true;
                    case "create" -> {
                        if (kind == Kind.STACK_SIDE) {
                            throw new IllegalArgumentException("a stack side has no create gate");
                        }
                        create = true;
                    }
                    default -> throw new IllegalArgumentException("unknown gate " + gate + " (enter, create)");
                }
            }
            if (!enter && !create) {
                throw new IllegalArgumentException("\"gates\" is empty: the rule would gate nothing (enter, create)");
            }
        }
        final IPAccessRequirement unlock = object.has("unlock") ? IPAccessRequirement.parse(object.get("unlock")) : null;
        boolean all = kind == Kind.STACK_SIDE;
        if (object.has("entities")) {
            final String entities = requiredString(object, "entities");
            if (!entities.equals("players") && !entities.equals("all")) {
                throw new IllegalArgumentException("entities is players or all, not " + entities);
            }
            all = entities.equals("all");
        }
        Component message = null;
        if (object.has("message")) {
            final JsonElement m = object.get("message");
            message = m.isJsonPrimitive() ? Component.literal(m.getAsString())
                    : ComponentSerialization.CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, registries), m).getOrThrow(
                    error -> new IllegalArgumentException("bad message: " + error));
        }
        boolean bypass = true;
        if (object.has("bypass")) {
            final String b = requiredString(object, "bypass");
            if (!b.equals("creative_and_spectator") && !b.equals("none")) {
                throw new IllegalArgumentException("bypass is creative_and_spectator or none, not " + b);
            }
            bypass = b.equals("creative_and_spectator");
        }
        return new IPAccessRule(id, kind, dimension, floor, generation, enter, create, unlock, all, message, bypass);
    }

    private static ResourceKey<Level> dimension(final String id) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id));
    }

    /** {@code object}'s {@code key}, which must be there. */
    private static JsonElement required(final JsonObject object, final String key) {
        final JsonElement value = object.get(key);
        if (value == null || value.isJsonNull()) {
            throw new IllegalArgumentException("missing \"" + key + "\"");
        }
        return value;
    }

    private static JsonObject requiredObject(final JsonObject object, final String key) {
        final JsonElement value = required(object, key);
        if (!value.isJsonObject()) {
            throw new IllegalArgumentException("\"" + key + "\" must be an object, not " + value);
        }
        return value.getAsJsonObject();
    }

    private static String requiredString(final JsonObject object, final String key) {
        return string(required(object, key), key);
    }

    /** {@code value} of {@code key} as a string: a list or object there is an error, not an exception of Gson's. */
    static String string(final JsonElement value, final String key) {
        if (!value.isJsonPrimitive()) {
            throw new IllegalArgumentException("\"" + key + "\" must be a string, not " + value);
        }
        return value.getAsString();
    }
}
