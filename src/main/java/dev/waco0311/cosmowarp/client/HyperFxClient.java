package dev.waco0311.cosmowarp.client;

import dev.waco0311.cosmowarp.Config;
import dev.waco0311.cosmowarp.network.HyperFxPayload;
import dev.waco0311.cosmowarp.network.HyperNavPayload;
import dev.waco0311.cosmowarp.world.ModDimensions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client side of the Hyper Drive:
 *  - charge: hyperspace distortion shader (shared with Warp Drive via WarpEffectClient), camera
 *    shake growing with the charge
 *  - jump: full-screen flash + a hard shake kick
 *  - while in Hyperspace: streaming star particles, pulsing fog, position readout HUD showing the
 *    equivalent real-space coordinates (x100)
 */
public final class HyperFxClient {

    private HyperFxClient() {}

    private record Charge(long startNanos, float totalSeconds, boolean exiting) {}

    private static final Map<BlockPos, Charge> charges = new ConcurrentHashMap<>();
    private static long flashStartNanos = -1L;
    private static boolean flashExiting = false;

    private static final float FLASH_SECONDS = 1.2f;

    public static void register() {
        NeoForge.EVENT_BUS.addListener(HyperFxClient::onCameraAngles);
        NeoForge.EVENT_BUS.addListener(HyperFxClient::onFogColor);
        NeoForge.EVENT_BUS.addListener(HyperFxClient::onRenderGui);
        NeoForge.EVENT_BUS.addListener(HyperFxClient::onClientTick);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            charges.clear();
            flashStartNanos = -1L;
        });
    }

    // --- Deep Hyperspace navigator ------------------------------------------------------------

    private static volatile List<HyperNavPayload.Entry> navBodies = List.of();

    public static void handleNav(HyperNavPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> navBodies = payload.bodies());
    }

    private static String prettyName(String id) {
        if (id.isEmpty()) return id;
        String s = id.replace('_', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static final String[] ARROWS = {"\u2191", "\u2197", "\u2192", "\u2198", "\u2193", "\u2199", "\u2190", "\u2196"};

    /** Arrow pointing at (dx,dz) relative to where the player looks. */
    private static String arrowTo(double dx, double dz, float playerYaw) {
        double target = Math.toDegrees(Math.atan2(-dx, dz)); // Minecraft yaw convention
        double rel = ((target - playerYaw) % 360 + 540) % 360 - 180; // -180..180, 0 = straight ahead
        int idx = (int) Math.floor(((rel + 360 + 22.5) % 360) / 45.0);
        return ARROWS[idx];
    }

    /** The body whose region of influence the player is in (smallest one), or null. */
    private static HyperNavPayload.Entry controllingBody(double x, double z) {
        HyperNavPayload.Entry best = null;
        for (HyperNavPayload.Entry e : navBodies) {
            double d = Math.hypot(e.x() - x, e.z() - z);
            boolean inside = e.roi() < 0 || d <= e.roi();
            if (inside && (best == null || (best.roi() < 0) || (e.roi() >= 0 && e.roi() < best.roi()))) best = e;
        }
        return best;
    }

    private static void renderNav(GuiGraphics g, Font font, Minecraft mc, int x, int y) {
        List<HyperNavPayload.Entry> bodies = navBodies;
        if (bodies.isEmpty() || mc.player == null) return;
        double px = mc.player.getX(), pz = mc.player.getZ();
        float yaw = mc.player.getYRot();

        List<HyperNavPayload.Entry> sorted = new java.util.ArrayList<>(bodies);
        sorted.sort(java.util.Comparator.comparingDouble(e -> Math.hypot(e.x() - px, e.z() - pz)));

        List<String> lines = new java.util.ArrayList<>();
        HyperNavPayload.Entry ctl = controllingBody(px, pz);
        lines.add(ctl != null
                ? Component.translatable("hud.cosmowarp.nav.exit_orbit", prettyName(ctl.name())).getString()
                : Component.translatable("hud.cosmowarp.nav.exit_free").getString());
        for (int i = 0; i < Math.min(5, sorted.size()); i++) {
            HyperNavPayload.Entry e = sorted.get(i);
            double dx = e.x() - px, dz = e.z() - pz;
            double d = Math.hypot(dx, dz);
            String inRoi = (e.roi() >= 0 && d <= e.roi()) ? " \u25CF" : "";
            lines.add(String.format("%s %s  %,.0f%s", arrowTo(dx, dz, yaw), prettyName(e.name()), d, inRoi));
        }

        int w = 0;
        for (String l : lines) w = Math.max(w, font.width(l));
        int h = lines.size() * 10 + 2;
        g.fill(x - 3, y - 3, x - 3 + w + 10, y + h, 0x90100820);
        g.fill(x - 3, y - 3, x - 1, y + h, 0xFFFFA040);
        for (int i = 0; i < lines.size(); i++) {
            g.drawString(font, lines.get(i), x + 2, y + i * 10, i == 0 ? 0xFFFFC080 : 0xFFFFFFFF);
        }
    }

    // Navigator markers use coloured dust (not END_ROD) so they never blend with the ambient
    // star streams, and addAlwaysVisibleParticle so they show past the normal 32-block limit.
    private static final DustParticleOptions ROI_DUST = new DustParticleOptions(new Vector3f(1.0f, 0.55f, 0.1f), 2.5f);
    private static final DustParticleOptions BODY_DUST = new DustParticleOptions(new Vector3f(0.95f, 0.95f, 1.0f), 2.0f);
    private static final DustParticleOptions BEACON_DUST = new DustParticleOptions(new Vector3f(1.0f, 0.3f, 0.1f), 3.5f);

    /** Orange ring at each nearby region-of-influence edge, white outline of the body, red-orange beacon at its centre. */
    private static void navParticles(Minecraft mc) {
        List<HyperNavPayload.Entry> bodies = navBodies;
        if (bodies.isEmpty() || mc.player == null || mc.level == null) return;
        double px = mc.player.getX(), py = mc.player.getY(), pz = mc.player.getZ();
        RandomSource r = mc.level.random;
        for (HyperNavPayload.Entry e : bodies) {
            double d = Math.hypot(e.x() - px, e.z() - pz);

            // region of influence edge: an arc of the circle facing the player
            if (e.roi() > 0 && Math.abs(d - e.roi()) < 128) {
                double base = Math.atan2(pz - e.z(), px - e.x());
                double span = Math.min(Math.PI, 160.0 / Math.max(e.roi(), 1));
                for (int i = 0; i < 20; i++) {
                    double a = base + (r.nextDouble() - 0.5) * 2 * span;
                    mc.level.addAlwaysVisibleParticle(ROI_DUST,
                            e.x() + Math.cos(a) * e.roi(), py + (r.nextDouble() - 0.5) * 4, e.z() + Math.sin(a) * e.roi(), 0, 0, 0);
                }
            }

            // the body itself (only meaningful once it is at least a block wide)
            if (e.radius() > 0.5 && d < e.radius() + 256) {
                for (int i = 0; i < 24; i++) {
                    double a = r.nextDouble() * Math.PI * 2;
                    double yy = (r.nextDouble() * 2 - 1) * e.radius();
                    double rr = Math.sqrt(Math.max(0, e.radius() * e.radius() - yy * yy));
                    mc.level.addAlwaysVisibleParticle(BODY_DUST,
                            e.x() + Math.cos(a) * rr, py + yy, e.z() + Math.sin(a) * rr, 0, 0, 0);
                }
            }

            // beacon column at the centre
            if (d < 800) {
                for (int i = 0; i < 10; i++) {
                    mc.level.addAlwaysVisibleParticle(BEACON_DUST,
                            e.x(), py - 48 + r.nextDouble() * 96, e.z(), 0, 0, 0);
                }
            }
        }
    }

    public static void handle(HyperFxPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            BlockPos key = payload.sourcePos();
            switch (payload.phase()) {
                case HyperFxPayload.PHASE_CHARGE_ENTER, HyperFxPayload.PHASE_CHARGE_EXIT -> {
                    boolean exiting = payload.phase() == HyperFxPayload.PHASE_CHARGE_EXIT;
                    charges.put(key, new Charge(System.nanoTime(), Math.max(0.05f, payload.ticks() / 20f), exiting));
                    WarpEffectClient.startTimed(key, payload.ticks());
                }
                case HyperFxPayload.PHASE_CANCEL -> {
                    charges.remove(key);
                    WarpEffectClient.stop(key);
                }
                case HyperFxPayload.PHASE_JUMP -> {
                    Charge c = charges.remove(key);
                    flashExiting = c != null && c.exiting();
                    WarpEffectClient.stop(key);
                    flashStartNanos = System.nanoTime();
                    LocalPlayer p = Minecraft.getInstance().player;
                    if (p != null) p.playSound(SoundEvents.TOTEM_USE, 0.6f, 1.6f);
                }
                default -> { }
            }
        });
    }

    // ------------------------------------------------------------------------------------------

    private static float seconds(long sinceNanos) {
        return (System.nanoTime() - sinceNanos) / 1_000_000_000f;
    }

    /** 0..1, strongest active charge; drops entries that overran by a few seconds. */
    private static float chargeProgress() {
        float best = 0f;
        for (Map.Entry<BlockPos, Charge> e : charges.entrySet()) {
            Charge c = e.getValue();
            float t = seconds(c.startNanos()) / c.totalSeconds();
            if (t > 1f + 3f / c.totalSeconds()) {
                charges.remove(e.getKey());
                continue;
            }
            best = Math.max(best, Math.min(1f, t));
        }
        return best;
    }

    /** 1 right at the jump, fading to 0. */
    private static float flashAmount() {
        if (flashStartNanos < 0) return 0f;
        float t = seconds(flashStartNanos) / FLASH_SECONDS;
        if (t >= 1f) {
            flashStartNanos = -1L;
            return 0f;
        }
        return 1f - t;
    }

    private static boolean inHyperspace() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && ModDimensions.isHyperspace(mc.level.dimension());
    }

    // --- camera shake --------------------------------------------------------------------------

    private static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!Config.HYPER_CAMERA_SHAKE.get()) return;
        float p = chargeProgress();
        float f = flashAmount();
        float amp = 1.2f * p * p + 3.0f * f * f;
        if (amp <= 0.001f) return;
        double t = System.nanoTime() / 1_000_000_000.0;
        event.setYaw(event.getYaw() + (float) (Math.sin(t * 37.0) * amp * 0.6));
        event.setPitch(event.getPitch() + (float) (Math.sin(t * 43.0 + 1.3) * amp * 0.6));
        event.setRoll(event.getRoll() + (float) (Math.sin(t * 29.0 + 2.1) * amp));
    }

    // --- fog -----------------------------------------------------------------------------------

    private static void onFogColor(ViewportEvent.ComputeFogColor event) {
        if (!inHyperspace()) return;
        double t = System.nanoTime() / 1_000_000_000.0;
        float pulse = (float) (0.5 + 0.5 * Math.sin(t * 0.8));
        event.setRed(0.10f + 0.12f * pulse);
        event.setGreen(0.04f + 0.05f * pulse);
        event.setBlue(0.25f + 0.20f * pulse);
    }

    // --- HUD: flash + hyperspace readout -------------------------------------------------------

    private static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        GuiGraphics g = event.getGuiGraphics();
        int w = g.guiWidth();
        int h = g.guiHeight();

        // charge vignette: a faint coloured border that thickens with the charge
        float p = chargeProgress();
        if (p > 0f) {
            int a = (int) (90 * p);
            int col = (a << 24) | 0x5A3CFF;
            int edge = (int) (6 + 30 * p);
            g.fill(0, 0, w, edge, col);
            g.fill(0, h - edge, w, h, col);
            g.fill(0, edge, edge, h - edge, col);
            g.fill(w - edge, edge, w, h - edge, col);
        }

        float f = flashAmount();
        if (f > 0f) {
            int a = (int) (255 * Math.min(1f, f * 1.3f));
            int rgb = flashExiting ? 0xE0F4FF : 0xEDE4FF;
            g.fill(0, 0, w, h, (a << 24) | rgb);
        }

        if (!inHyperspace() || !Config.HYPER_HUD.get() || mc.player == null || mc.options.hideGui) return;

        Font font = mc.font;
        Vec3 pos = mc.player.position();
        boolean deep = mc.level.dimension().equals(ModDimensions.HYPERSPACE_DEEP);
        double scale = ModDimensions.scaleOf(mc.level.dimension());
        double speed = mc.player.getDeltaMovement().horizontalDistance() * 20.0 * scale;

        String l1, l2, l3;
        if (deep) {
            // 1 Deep Hyperspace block = scale metres; show the solar-frame position in million km.
            double mkmX = pos.x * scale / 1.0e9, mkmZ = pos.z * scale / 1.0e9;
            l1 = Component.translatable("hud.cosmowarp.hyperspace_deep.title", String.format("%,.0f", scale)).getString();
            l2 = Component.translatable("hud.cosmowarp.hyperspace_deep.solar_pos",
                    String.format("%.2f", mkmX), String.format("%.2f", mkmZ)).getString();
            l3 = Component.translatable("hud.cosmowarp.hyperspace_deep.speed", String.format("%,.0f", speed / 1000.0)).getString();
        } else {
            long realX = Math.round(pos.x * scale);
            long realZ = Math.round(pos.z * scale);
            l1 = Component.translatable("hud.cosmowarp.hyperspace.title").getString();
            l2 = Component.translatable("hud.cosmowarp.hyperspace.real_pos", realX, realZ).getString();
            l3 = Component.translatable("hud.cosmowarp.hyperspace.speed", String.format("%.0f", speed)).getString();
        }

        int boxW = Math.max(font.width(l1), Math.max(font.width(l2), font.width(l3))) + 10;
        int x = 6, y = 6;
        g.fill(x - 3, y - 3, x - 3 + boxW, y + 33, 0x90100820);
        g.fill(x - 3, y - 3, x - 1, y + 33, 0xFFB48CFF);
        g.drawString(font, l1, x + 2, y, 0xFFD8C8FF);
        g.drawString(font, l2, x + 2, y + 11, 0xFFFFFFFF);
        g.drawString(font, l3, x + 2, y + 22, 0xFFA0A0C0);
        if (deep) renderNav(g, font, mc, x, y + 42);
    }

    // --- ambient streaming stars ---------------------------------------------------------------

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.level == null || mc.player == null) return;
        if (mc.level.dimension().equals(ModDimensions.HYPERSPACE_DEEP)) navParticles(mc);
        if (!inHyperspace() || !Config.HYPER_AMBIENT_PARTICLES.get()) return;

        RandomSource r = mc.level.random;
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getLookAngle();
        Vec3 flow = new Vec3(-look.x, 0, -look.z);
        if (flow.lengthSqr() < 1.0e-4) flow = new Vec3(1, 0, 0);
        flow = flow.normalize().scale(1.4);

        for (int i = 0; i < 8; i++) {
            double ox = (r.nextDouble() - 0.5) * 48;
            double oy = (r.nextDouble() - 0.5) * 24;
            double oz = (r.nextDouble() - 0.5) * 48;
            if (ox * ox + oz * oz < 36) continue; // keep the area right around the player clear
            mc.level.addParticle(ParticleTypes.END_ROD, eye.x + ox, eye.y + oy, eye.z + oz, flow.x, 0, flow.z);
        }
        if (r.nextFloat() < 0.15f) {
            mc.level.addParticle(ParticleTypes.ELECTRIC_SPARK,
                    eye.x + (r.nextDouble() - 0.5) * 30, eye.y + (r.nextDouble() - 0.5) * 15,
                    eye.z + (r.nextDouble() - 0.5) * 30, 0, 0, 0);
        }
    }
}
