package dev.waco0311.cosmowarp.compat.cosmonautics;

import dev.devce.rocketnautics.api.orbit.DeepSpaceHelper;
import dev.devce.rocketnautics.content.RocketDimensions;
import dev.devce.rocketnautics.content.orbit.DeepSpaceData;
import dev.devce.rocketnautics.content.orbit.DeepSpaceInstance;
import dev.devce.rocketnautics.content.orbit.universe.DeepSpacePosition;
import dev.devce.rocketnautics.content.orbit.universe.PointGravitySource;
import dev.devce.rocketnautics.content.orbit.universe.UniverseDefinition;
import dev.devce.rocketnautics.shaded.hipparchus.geometry.euclidean.threed.Vector3D;
import dev.devce.rocketnautics.shaded.orekit.frames.Frame;
import dev.devce.rocketnautics.shaded.orekit.time.AbsoluteDate;
import dev.devce.rocketnautics.shaded.orekit.utils.TimeStampedPVCoordinates;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.waco0311.cosmowarp.Cosmonauticswarpdrive;
import dev.waco0311.cosmowarp.util.SafeWarp;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import dev.devce.rocketnautics.content.orbit.universe.CubePlanet;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Everything that touches Create: Cosmonautics' Deep Space lives here, so the rest of cosmowarp
 * only sees plain doubles / byte arrays.
 *
 * How Cosmonautics models Deep Space (read from 26.08.307):
 *  - each ship sits in its own DeepSpaceInstance (a box of chunks in the deep_space dimension);
 *    its real position is a Keplerian orbit (DeepSpacePosition) around the controlling body
 *  - units: 1 block = 1 unit; planets orbit around +Y, so the orbital plane is X/Z
 *  - instance block axes == orbit frame axes (velocity is added to the orbit without rotation,
 *    see their SubLevelPhysicsSystemMixin), so hyperspace X/Z maps straight onto frame X/Z
 *
 * "Solar" coordinates below = position in the frame of the gravity source with the largest
 * region of influence (the star), i.e. one fixed frame for the whole system.
 */
public final class DeepSpaceBridge {

    private DeepSpaceBridge() {}

    public static boolean isDeepSpace(Level level) {
        return DeepSpaceHelper.isDeepSpace(level);
    }

    public static ResourceKey<Level> deepSpaceKey() {
        return RocketDimensions.DEEP_SPACE;
    }

    /** What the Hyper Drive stores when leaving Deep Space. */
    public record Snapshot(byte[] orbit, double solarX, double solarY, double solarZ) {}

    /** Reads the orbit of the instance the ship is in. Null if it isn't in a valid instance. */
    @Nullable
    public static Snapshot capture(ServerLevel deepSpace, double shipX, double shipZ) {
        try {
            DeepSpaceData data = DeepSpaceData.getInstance(deepSpace.getServer());
            DeepSpaceInstance instance = data.getInstanceForPos((int) shipX, (int) shipZ);
            if (instance == null || instance.isCorrupted()) return null;

            UniverseDefinition universe = data.getUniverse();
            DeepSpacePosition pos = instance.getPosition();
            Vector3D solar = pos.getPosition(solarFrame(universe));

            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            pos.write(buf, universe);
            byte[] bytes = new byte[buf.readableBytes()];
            buf.readBytes(bytes);
            buf.release();

            return new Snapshot(bytes, solar.getX(), solar.getY(), solar.getZ());
        } catch (Exception e) {
            Cosmonauticswarpdrive.LOGGER.warn("cosmowarp: could not read Deep Space orbit", e);
            return null;
        }
    }

    /**
     * Puts the ship into a fresh Deep Space instance and warps it there.
     *
     * @param savedOrbit if non-null, continue this orbit (propagated to "now") -- used when the ship
     *                   barely moved in Hyperspace, so a round trip lands back on its own orbit
     * @return the arrival position in the deep_space dimension, or null on failure (nothing moved)
     */
    @Nullable
    public static Vector3d release(MinecraftServer server, ServerSubLevel ship, @Nullable byte[] savedOrbit,
                                   double solarX, double solarY, double solarZ) {
        ServerLevel deepSpace = server.getLevel(RocketDimensions.DEEP_SPACE);
        if (deepSpace == null) return null;
        try {
            DeepSpaceData data = DeepSpaceData.getInstance(server);
            UniverseDefinition universe = data.getUniverse();
            AbsoluteDate now = data.getUniverseTime();

            DeepSpaceInstance instance = data.claimNewInstance((int) (ship.boundingBox().size().length() / 8.0 + 2.0));
            DeepSpacePosition target = instance.getPosition();

            boolean done = false;
            if (savedOrbit != null) {
                DeepSpacePosition old = new DeepSpacePosition();
                FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(savedOrbit));
                if (old.read(buf, universe)) {
                    // Kepler orbits are analytic: just evaluate the old orbit at the current time.
                    target.init(universe, old.getFrame(), old.getPVCoords(now));
                    done = true;
                }
            }
            if (!done) {
                parkInCircularOrbit(target, universe, now, new Vector3D(solarX, solarY, solarZ));
            }
            target.setLocalUniverseTicks(data.getUniverseTicks());
            instance.forceClientSync();
            data.setDirty();

            Vector3d center = new Vector3d(instance.getCenter());
            SafeWarp.warp(ship, deepSpace, center);
            return center;
        } catch (Exception e) {
            Cosmonauticswarpdrive.LOGGER.error("cosmowarp: could not place ship into Deep Space", e);
            return null;
        }
    }

    /**
     * Sends the player a Cosmonautics position packet for "the orbit you'd get if you dropped out
     * here now", so the Hologram Table (see HologramTableRendererMixin) shows them in Deep
     * Hyperspace.
     */
    public static void sendPreviewPosition(MinecraftServer server, net.minecraft.server.level.ServerPlayer player,
                                           double solarX, double solarY, double solarZ) {
        try {
            DeepSpaceData data = DeepSpaceData.getInstance(server);
            UniverseDefinition universe = data.getUniverse();
            DeepSpacePosition preview = new DeepSpacePosition();
            parkInCircularOrbit(preview, universe, data.getUniverseTime(), new Vector3D(solarX, solarY, solarZ));
            preview.setLocalUniverseTicks(data.getUniverseTicks());
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                    dev.devce.rocketnautics.network.DeepSpacePositionPayload.of(preview, universe));
        } catch (Exception e) {
            Cosmonauticswarpdrive.LOGGER.debug("cosmowarp: preview position failed", e);
        }
    }

    /** Circular, prograde (around +Y) orbit around whichever body controls that point. */
    private static void parkInCircularOrbit(DeepSpacePosition target, UniverseDefinition universe,
                                            AbsoluteDate now, Vector3D solarPos) {
        Frame solar = solarFrame(universe);
        PointGravitySource src = controllingSource(universe, now, solarPos, solar);
        if (src == null) {
            target.init(universe, solar, new TimeStampedPVCoordinates(now, solarPos, Vector3D.PLUS_J));
            return;
        }
        Vector3D rel = src.posInMyFrame(now, solarPos, solar);
        double r = Math.max(1.0, rel.getNorm());

        // Don't park inside the body / its atmosphere: same safe altitude as Cosmonautics' /rn orbit.
        double minR = minimumParkingRadius(universe, src);
        if (r < minR) {
            rel = rel.getNorm() < 1.0e-6 ? new Vector3D(minR, 0, 0) : rel.scalarMultiply(minR / rel.getNorm());
            r = minR;
        }
        Vector3D dir = Vector3D.crossProduct(Vector3D.PLUS_J, rel);
        if (dir.getNorm() < 1.0e-9) dir = Vector3D.PLUS_I; // straight above/below the pole
        dir = dir.scalarMultiply(1.0 / dir.getNorm());
        Vector3D vel = dir.scalarMultiply(Math.sqrt(src.mu() / r));
        target.init(universe, src.orekitFrame(), new TimeStampedPVCoordinates(now, rel, vel));
    }

    /**
     * Lowest circular orbit that never touches the body's atmosphere-transition zone.
     * Cosmonautics planets are CUBES by default and the transition check is per-axis (distance
     * outside the cube), so a circle of radius R+h still dips inside near the corners/edges --
     * which made Cosmonautics immediately drop the players into the planet dimension and leave
     * the ship behind. A circle of radius sqrt(3)*(R+h) clears the expanded cube in any
     * orientation. Capped below the region of influence so we still orbit this body.
     */
    private static double minimumParkingRadius(UniverseDefinition universe, PointGravitySource src) {
        CubePlanet planet = planetFor(universe, src);
        if (planet == null) return 1.0;
        double clear = planet.linkedDimension() != null
                ? planet.radius() + planet.linkedDimension().transitionHeight() * 1.2
                : planet.radius() * 1.5;
        if (!DeepSpaceHelper.isSphereShape()) clear *= Math.sqrt(3.0);
        if (Double.isFinite(src.roi())) clear = Math.min(clear, src.roi() * 0.9);
        return clear;
    }

    @Nullable
    private static CubePlanet planetFor(UniverseDefinition universe, PointGravitySource src) {
        String name = src.frame().getName();
        for (CubePlanet p : universe.getPlanets()) {
            if (p.frame().getName().equalsIgnoreCase(name)) return p;
        }
        return null;
    }

    /** A gravity source as seen from Deep Hyperspace. x/z/roi/radius are in solar-frame blocks (unscaled). */
    public record Body(String name, double x, double y, double z, double roi, double radius) {}

    /** Every gravity source's current solar-frame position, for the Deep Hyperspace navigator. */
    public static List<Body> bodies(MinecraftServer server) {
        List<Body> out = new ArrayList<>();
        try {
            DeepSpaceData data = DeepSpaceData.getInstance(server);
            UniverseDefinition universe = data.getUniverse();
            AbsoluteDate now = data.getUniverseTime();
            Frame solar = solarFrame(universe);
            for (PointGravitySource s : universe.getGravitySources()) {
                Vector3D p = s.getPosition(now, solar);
                CubePlanet planet = planetFor(universe, s);
                double roi = Double.isFinite(s.roi()) ? s.roi() : -1;
                out.add(new Body(s.frame().getName(), p.getX(), p.getY(), p.getZ(), roi,
                        planet != null ? planet.radius() : 0));
            }
        } catch (Exception e) {
            Cosmonauticswarpdrive.LOGGER.warn("cosmowarp: could not read Deep Space bodies", e);
        }
        return out;
    }

    /** Same rule Cosmonautics uses: the smallest region of influence that contains the point. */
    @Nullable
    private static PointGravitySource controllingSource(UniverseDefinition universe, AbsoluteDate date,
                                                        Vector3D pos, Frame frame) {
        PointGravitySource best = null;
        double bestRoi = Double.POSITIVE_INFINITY;
        for (PointGravitySource s : universe.getGravitySources()) {
            double d2 = s.posInMyFrame(date, pos, frame).getNormSq();
            if (s.roi() * s.roi() >= d2 && s.roi() < bestRoi) {
                best = s;
                bestRoi = s.roi();
            }
        }
        return best;
    }

    /** Frame of the gravity source with the largest region of influence (the star). */
    private static Frame solarFrame(UniverseDefinition universe) {
        Collection<PointGravitySource> sources = universe.getGravitySources();
        PointGravitySource biggest = null;
        for (PointGravitySource s : sources) {
            if (biggest == null || s.roi() > biggest.roi()) biggest = s;
        }
        if (biggest == null) throw new IllegalStateException("universe has no gravity sources");
        return biggest.orekitFrame();
    }
}
