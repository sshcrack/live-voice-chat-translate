package me.sshcrack.live_voice_translate.client;

//? if >=1.20.1 && <=1.21.1 {

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * Base for this mod's screens: a centered column of wrapped text and widgets, buttons at the bottom. With
 * {@link #onboardingStyle()} the layout follows Simple Voice Chat's onboarding screens (title 20 px from the top,
 * centered text, Back/Next row 20 px above the bottom), so the two setups feel like one.
 */
abstract class LayoutScreen extends Screen {

    static final int WHITE = 0xFFFFFF;
    static final int GRAY = 0xA0A0A0;
    static final int GREEN = 0x55FF55;
    static final int RED = 0xFF5555;
    static final int GOLD = 0xFFAA00;
    static final int AQUA = 0x55FFFF;

    private static final class Line {
        final FormattedCharSequence text;
        final int x, y, color;

        Line(FormattedCharSequence text, int x, int y, int color) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.color = color;
        }
    }

    protected final Screen parent;
    private final List<Line> lines = new ArrayList<>();
    /** Next free y while laying out in {@link #init()}. */
    protected int cursorY;

    protected LayoutScreen(Component title, Screen parent) {
        super(title);
        this.parent = parent;
    }

    /** Simple Voice Chat onboarding look; used by the setup pages. */
    protected boolean onboardingStyle() {
        return false;
    }

    protected int columnWidth() {
        return Math.min(width - 24, 400);
    }

    private int titleY() {
        return onboardingStyle() ? 20 : 8;
    }

    protected int buttonsY() {
        return onboardingStyle() ? height - 40 : height - 26;
    }

    protected int left() {
        return (width - columnWidth()) / 2;
    }

    @Override
    protected void init() {
        lines.clear();
        cursorY = onboardingStyle() ? titleY() + 9 + 8 + 4 : 24;
    }

    /** Adds wrapped text at the cursor. */
    protected void text(Component text, int color) {
        // Onboarding style centers paragraphs like Simple Voice Chat; indented list items stay left-aligned.
        boolean center = onboardingStyle() && !text.getString().startsWith(" ");
        for (FormattedCharSequence line : font.split(text, columnWidth())) {
            int x = center ? left() + (columnWidth() - font.width(line)) / 2 : left();
            lines.add(new Line(line, x, cursorY, color));
            cursorY += 10;
        }
    }

    protected void text(String text, int color) {
        text(Component.literal(text), color);
    }

    protected void gap(int pixels) {
        cursorY += pixels;
    }

    /** A full-width button at the cursor. */
    protected Button rowButton(Component label, Button.OnPress onPress, String tooltip) {
        Button.Builder builder = Button.builder(label, onPress).bounds(left(), cursorY, columnWidth(), 20);
        if (tooltip != null) builder.tooltip(Tooltip.create(Component.literal(tooltip)));
        Button button = addRenderableWidget(builder.build());
        cursorY += 24;
        return button;
    }

    /** Bottom row of buttons, left to right, sharing the column width. */
    protected List<Button> bottomButtons(Object... labelsAndActions) {
        int count = labelsAndActions.length / 2;
        int gapX = 4;
        int w = (columnWidth() - gapX * (count - 1)) / count;
        List<Button> buttons = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Component label = (Component) labelsAndActions[i * 2];
            Button.OnPress action = (Button.OnPress) labelsAndActions[i * 2 + 1];
            buttons.add(addRenderableWidget(Button.builder(label, action)
                .bounds(left() + i * (w + gapX), buttonsY(), w, 20).build()));
        }
        return buttons;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        //? if <1.20.2 {
        /*renderBackground(graphics);
        *///?}
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, titleY(), WHITE);
        for (Line line : lines) graphics.drawString(font, line.text, line.x, line.y, line.color);
        renderExtra(graphics, mouseX, mouseY);
    }

    /** Text that changes while the screen is open (status lines). */
    protected void renderExtra(GuiGraphics graphics, int mouseX, int mouseY) {
    }

    protected void drawLine(GuiGraphics graphics, Component text, int y, int color) {
        int yy = y;
        for (FormattedCharSequence line : font.split(text, columnWidth())) {
            graphics.drawString(font, line, left(), yy, color);
            yy += 10;
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
//?}
