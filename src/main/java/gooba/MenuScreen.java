package gooba;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

public class MenuScreen extends Screen {
    public MenuScreen() { super(Text.literal("Gooba")); }

    private void toggle(String name, int y, java.util.function.Supplier<Boolean> get, Runnable flip) {
        ButtonWidget[] ref = new ButtonWidget[1];
        ref[0] = ButtonWidget.builder(label(name, get.get()), b -> {
            flip.run();
            b.setMessage(label(name, get.get()));
        }).dimensions(width / 2 - 80, y, 160, 20).build();
        addDrawableChild(ref[0]);
    }

    private static Text label(String n, boolean on) {
        return Text.literal(n + ": " + (on ? "AAN" : "UIT"));
    }

    @Override
    protected void init() {
        int y = height / 2 - 80;
        toggle("Chest ESP", y, () -> GoobaClient.espOn, () -> GoobaClient.espOn = !GoobaClient.espOn);
        toggle("Radar", y += 24, () -> GoobaClient.radarOn, () -> GoobaClient.radarOn = !GoobaClient.radarOn);
        toggle("Waypoints", y += 24, () -> GoobaClient.waypointsOn, () -> GoobaClient.waypointsOn = !GoobaClient.waypointsOn);
        toggle("Instant Crystal", y += 24, () -> GoobaClient.crystalOn, () -> GoobaClient.crystalOn = !GoobaClient.crystalOn);
        toggle("Instant Totem", y += 24, () -> GoobaClient.totemOn, () -> GoobaClient.totemOn = !GoobaClient.totemOn);
        toggle("Instant Anchor", y += 24, () -> GoobaClient.anchorOn, () -> GoobaClient.anchorOn = !GoobaClient.anchorOn);
    }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        super.render(ctx, mx, my, delta);
        ctx.drawCenteredTextWithShadow(textRenderer, "Gooba - singleplayer", width / 2, height / 2 - 105, 0xFFFFFFFF);
    }
}
