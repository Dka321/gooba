package gooba;

import com.google.gson.*;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.*;
import net.minecraft.block.entity.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.WorldChunk;
import org.lwjgl.glfw.GLFW;

import java.nio.file.*;
import java.util.*;

public class GoobaClient implements ClientModInitializer {
    // ---- module flags ----
    public static boolean espOn = true, radarOn = true, waypointsOn = true;
    public static boolean crystalOn, totemOn, anchorOn;

    record Target(BlockPos pos, int color, String type) {}
    record Waypoint(String name, int x, int y, int z) {}

    static final List<Target> targets = new ArrayList<>();
    static final List<Waypoint> waypoints = new ArrayList<>();
    static final int RANGE = 64;
    static KeyBinding menuKey;
    static int tickCount;
    static final Path WP_FILE = FabricLoader.getInstance().getConfigDir().resolve("gooba_waypoints.json");

    @Override
    public void onInitializeClient() {
        menuKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.gooba.menu",
                InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT,
                KeyBinding.Category.create(Identifier.of("gooba", "main"))));
        loadWaypoints();

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        HudElementRegistry.attachElementAfter(VanillaHudElements.MISC_OVERLAYS,
                Identifier.of("gooba", "hud"), (ctx, tc) -> render(ctx));
        ClientCommandRegistrationCallback.EVENT.register((d, reg) -> d.register(
            ClientCommandManager.literal("wp")
                .then(ClientCommandManager.literal("add").then(ClientCommandManager.argument("naam", StringArgumentType.word())
                    .executes(c -> {
                        var p = MinecraftClient.getInstance().player;
                        waypoints.add(new Waypoint(StringArgumentType.getString(c, "naam"), p.getBlockX(), p.getBlockY(), p.getBlockZ()));
                        saveWaypoints();
                        c.getSource().sendFeedback(Text.literal("Waypoint opgeslagen"));
                        return 1;
                    })))
                .then(ClientCommandManager.literal("del").then(ClientCommandManager.argument("naam", StringArgumentType.word())
                    .executes(c -> {
                        waypoints.removeIf(w -> w.name().equals(StringArgumentType.getString(c, "naam")));
                        saveWaypoints();
                        c.getSource().sendFeedback(Text.literal("Verwijderd"));
                        return 1;
                    })))
                .then(ClientCommandManager.literal("list").executes(c -> {
                    for (Waypoint w : waypoints)
                        c.getSource().sendFeedback(Text.literal(w.name() + " " + w.x() + " " + w.y() + " " + w.z()));
                    return 1;
                }))));
    }

    // ---------------- tick ----------------
    void tick(MinecraftClient mc) {
        if (mc.player == null || mc.world == null) return;
        while (menuKey.wasPressed()) mc.setScreen(new MenuScreen());
        tickCount++;
        if (tickCount % 20 == 0) scanContainers(mc);

        // PvP-modules werken alleen in singleplayer
        if (!mc.isInSingleplayer()) return;
        if (mc.currentScreen != null) return;
        if (totemOn) instantTotem(mc);
        if (anchorOn && instantAnchor(mc)) return;
        if (crystalOn) instantCrystal(mc);
    }

    void scanContainers(MinecraftClient mc) {
        targets.clear();
        ClientPlayerEntity p = mc.player;
        int cx = p.getBlockX() >> 4, cz = p.getBlockZ() >> 4, r = (RANGE >> 4) + 1;
        for (int x = cx - r; x <= cx + r; x++)
            for (int z = cz - r; z <= cz + r; z++) {
                WorldChunk ch = mc.world.getChunkManager().getWorldChunk(x, z);
                if (ch == null) continue;
                for (BlockEntity be : ch.getBlockEntities().values()) {
                    BlockPos bp = be.getPos();
                    double ddx = bp.getX() + 0.5 - p.getX(), ddy = bp.getY() + 0.5 - p.getY(), ddz = bp.getZ() + 0.5 - p.getZ();
                    if (ddx * ddx + ddy * ddy + ddz * ddz > RANGE * RANGE) continue;
                    if (be instanceof ShulkerBoxBlockEntity) targets.add(new Target(bp, 0xFFFF55FF, "shulker"));
                    else if (be instanceof BarrelBlockEntity) targets.add(new Target(bp, 0xFFFFAA00, "barrel"));
                    else if (be instanceof ChestBlockEntity) targets.add(new Target(bp, 0xFF55FFFF, "chest"));
                }
            }
    }

    // ---------------- instant modules ----------------
    void instantTotem(MinecraftClient mc) {
        var p = mc.player;
        if (p.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) return;
        for (int i = 0; i < 36; i++) {
            if (p.getInventory().getStack(i).isOf(Items.TOTEM_OF_UNDYING)) {
                int slot = i < 9 ? i + 36 : i;
                mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, slot, 40, SlotActionType.SWAP, p);
                return;
            }
        }
    }

    void instantCrystal(MinecraftClient mc) {
        var p = mc.player;
        HitResult h = mc.crosshairTarget;
        if (h instanceof EntityHitResult e && e.getEntity() instanceof EndCrystalEntity) {
            mc.interactionManager.attackEntity(p, e.getEntity());
            p.swingHand(Hand.MAIN_HAND);
        } else if (h instanceof BlockHitResult b && h.getType() == HitResult.Type.BLOCK
                && p.getMainHandStack().isOf(Items.END_CRYSTAL)) {
            Block blk = mc.world.getBlockState(b.getBlockPos()).getBlock();
            if (blk == Blocks.OBSIDIAN || blk == Blocks.BEDROCK) {
                mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, b);
                p.swingHand(Hand.MAIN_HAND);
            }
        }
    }

    /** returns true als er deze tick een actie is gedaan */
    boolean instantAnchor(MinecraftClient mc) {
        var p = mc.player;
        if (!(mc.crosshairTarget instanceof BlockHitResult b) || b.getType() != HitResult.Type.BLOCK) return false;
        var state = mc.world.getBlockState(b.getBlockPos());
        if (state.isOf(Blocks.RESPAWN_ANCHOR)) {
            int charges = state.get(RespawnAnchorBlock.CHARGES);
            int glow = findHotbar(p, Items.GLOWSTONE);
            if (charges == 0 && glow >= 0) {
                p.getInventory().setSelectedSlot(glow);
                mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, b);
                return true;
            }
            if (charges > 0) {
                for (int i = 0; i < 9; i++)
                    if (!p.getInventory().getStack(i).isOf(Items.GLOWSTONE)) { p.getInventory().setSelectedSlot(i); break; }
                mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, b);
                return true;
            }
        } else if (p.getMainHandStack().isOf(Items.RESPAWN_ANCHOR)) {
            mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, b);
            return true;
        }
        return false;
    }

    static int findHotbar(ClientPlayerEntity p, net.minecraft.item.Item item) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getStack(i).isOf(item)) return i;
        return -1;
    }

    // ---------------- rendering (HUD) ----------------
    void render(DrawContext ctx) {
        var mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null || mc.options.hudHidden) return;
        if (espOn) for (Target t : targets) boxEsp(ctx, mc, t.pos(), t.color());
        if (waypointsOn) for (Waypoint w : waypoints) {
            Vec3d s = project(mc, new Vec3d(w.x() + .5, w.y() + 1, w.z() + .5));
            if (s != null) {
                int dist = (int) Math.sqrt(Math.pow(w.x() - mc.player.getX(), 2) + Math.pow(w.y() - mc.player.getY(), 2) + Math.pow(w.z() - mc.player.getZ(), 2));
                ctx.drawCenteredTextWithShadow(mc.textRenderer, w.name() + " [" + dist + "m]", (int) s.x, (int) s.y, 0xFF55FF55);
            }
        }
        if (radarOn) radar(ctx, mc);
    }

    void radar(DrawContext ctx, MinecraftClient mc) {
        int size = 90, half = size / 2;
        int cx = mc.getWindow().getScaledWidth() - half - 6, cy = half + 6;
        ctx.fill(cx - half, cy - half, cx + half, cy + half, 0x99000000);
        ctx.fill(cx - half, cy - half, cx + half, cy - half + 1, 0xFFFFFFFF);
        ctx.fill(cx - half, cy + half - 1, cx + half, cy + half, 0xFFFFFFFF);
        ctx.fill(cx - half, cy - half, cx - half + 1, cy + half, 0xFFFFFFFF);
        ctx.fill(cx + half - 1, cy - half, cx + half, cy + half, 0xFFFFFFFF);
        ctx.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFFFFFFFF); // speler
        double yaw = Math.toRadians(mc.player.getYaw());
        double fx = -Math.sin(yaw), fz = Math.cos(yaw), rx = -Math.cos(yaw), rz = -Math.sin(yaw);
        double scale = (half - 2.0) / RANGE;
        for (Target t : targets) dot(ctx, mc, t.pos().getX() + .5, t.pos().getZ() + .5, fx, fz, rx, rz, cx, cy, half, scale, t.color());
        if (waypointsOn) for (Waypoint w : waypoints)
            dot(ctx, mc, w.x() + .5, w.z() + .5, fx, fz, rx, rz, cx, cy, half, scale, 0xFF55FF55);
        // "bases": clusters van 4+ containers binnen 8 blokken
        for (Target a : targets) {
            int n = 0;
            for (Target b : targets) if (a.pos().getSquaredDistance(b.pos()) < 64) n++;
            if (n >= 4) dot(ctx, mc, a.pos().getX() + .5, a.pos().getZ() + .5, fx, fz, rx, rz, cx, cy, half, scale, 0xFFFF3333);
        }
    }

    void dot(DrawContext ctx, MinecraftClient mc, double x, double z, double fx, double fz, double rx, double rz,
             int cx, int cy, int half, double scale, int color) {
        double dx = x - mc.player.getX(), dz = z - mc.player.getZ();
        double fwd = dx * fx + dz * fz, right = dx * rx + dz * rz;
        int sx = cx + (int) (right * scale), sy = cy - (int) (fwd * scale);
        if (Math.abs(sx - cx) >= half - 1 || Math.abs(sy - cy) >= half - 1) return;
        ctx.fill(sx - 1, sy - 1, sx + 2, sy + 2, color);
    }

    // 3D -> scherm projectie (werkt door muren heen)
    void boxEsp(DrawContext ctx, MinecraftClient mc, BlockPos bp, int color) {
        Box b = new Box(bp);
        double minX = 1e9, minY = 1e9, maxX = -1e9, maxY = -1e9;
        for (int i = 0; i < 8; i++) {
            Vec3d c = new Vec3d((i & 1) == 0 ? b.minX : b.maxX, (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ);
            Vec3d s = project(mc, c);
            if (s == null) return;
            minX = Math.min(minX, s.x); maxX = Math.max(maxX, s.x);
            minY = Math.min(minY, s.y); maxY = Math.max(maxY, s.y);
        }
        int x1 = (int) minX, y1 = (int) minY, x2 = (int) maxX, y2 = (int) maxY;
        ctx.fill(x1, y1, x2, y1 + 1, color); ctx.fill(x1, y2, x2 + 1, y2 + 1, color);
        ctx.fill(x1, y1, x1 + 1, y2, color); ctx.fill(x2, y1, x2 + 1, y2, color);
    }

    Vec3d project(MinecraftClient mc, Vec3d p) {
        var pl = mc.player;
        Vec3d eye = pl.getEyePos(), d = p.subtract(eye);
        double yaw = Math.toRadians(pl.getYaw()), pitch = Math.toRadians(pl.getPitch());
        Vec3d f = new Vec3d(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
        Vec3d r = new Vec3d(-Math.cos(yaw), 0, -Math.sin(yaw));
        Vec3d u = r.crossProduct(f);
        double z = d.dotProduct(f);
        if (z < 0.1) return null;
        double w = mc.getWindow().getScaledWidth(), h = mc.getWindow().getScaledHeight();
        double th = Math.tan(Math.toRadians(mc.options.getFov().getValue()) / 2);
        double sx = w / 2 + (d.dotProduct(r) / (z * th * (w / h))) * (w / 2);
        double sy = h / 2 - (d.dotProduct(u) / (z * th)) * (h / 2);
        return new Vec3d(sx, sy, 0);
    }

    // ---------------- waypoints opslag ----------------
    void saveWaypoints() {
        try {
            JsonArray a = new JsonArray();
            for (Waypoint w : waypoints) {
                JsonObject o = new JsonObject();
                o.addProperty("n", w.name()); o.addProperty("x", w.x()); o.addProperty("y", w.y()); o.addProperty("z", w.z());
                a.add(o);
            }
            Files.writeString(WP_FILE, a.toString());
        } catch (Exception ignored) {}
    }

    void loadWaypoints() {
        try {
            if (!Files.exists(WP_FILE)) return;
            for (JsonElement e : JsonParser.parseString(Files.readString(WP_FILE)).getAsJsonArray()) {
                JsonObject o = e.getAsJsonObject();
                waypoints.add(new Waypoint(o.get("n").getAsString(), o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt()));
            }
        } catch (Exception ignored) {}
    }
}
