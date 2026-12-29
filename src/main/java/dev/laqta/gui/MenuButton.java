package dev.laqta.gui;

import dev.laqta.Laqta;
import dev.laqta.core.Lang;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

/** Laqta's picture in the corner of the game's menus. */
public final class MenuButton extends AbstractButton {
    private final Runnable action;

    public MenuButton(Runnable action) {
        super(4, 4, 24, 24, Component.literal(Lang.tr("laqta.title")));
        this.action = action;
        setTooltip(Tooltip.create(getMessage()));
    }

    @Override
    public void onPress(InputWithModifiers input) { action.run(); }

    @Override
    protected void renderContents(GuiGraphics g, int mouseX, int mouseY, float delta) {
        if (isHoveredOrFocused()) g.fill(getX() - 1, getY() - 1, getRight() + 1, getBottom() + 1, 0xFF35F0C5);
        g.blit(RenderPipelines.GUI_TEXTURED, Laqta.id("icon.png"), getX(), getY(), 0, 0, width, height, 256, 256, 256, 256);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }
}
