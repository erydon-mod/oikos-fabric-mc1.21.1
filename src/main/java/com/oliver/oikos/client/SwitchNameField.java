package com.oliver.oikos.client;

import com.oliver.oikos.options.FamilyUi;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

/**
 * Keep vanilla keyboard, selection and clipboard handling. TextFieldWidget measures unstyled
 * strings for mouse positions and scrolling, so a render provider alone misplaces the cursor
 * when the resource pack changes the default font.
 */
final class SwitchNameField extends TextFieldWidget {
    private final TextRenderer renderer;
    private final Text hint;
    private final Style style;
    private int anchor, first, blink;

    SwitchNameField(TextRenderer renderer, int x, int y, int width, Text title, Text hint) {
        super(renderer, x, y, width, 12, title);
        this.renderer = renderer;
        this.hint = hint;
        this.style = FamilyUi.text("").getStyle();
        setDrawsBackground(false);
    }

    void tick() {
        blink++;
    }

    @Override public void setSelectionEnd(int index) {
        super.setSelectionEnd(index);
        anchor = MathHelper.clamp(index, 0, getText().length());
    }

    private String visibleText() {
        var handler = renderer.getTextHandler();
        String value = getText();
        int cursor = getCursor();
        int space = getInnerWidth() - 1;
        // Scroll just far enough to show the caret. Backfill after deleting text.
        String before = handler.trimToWidthBackwards(value.substring(0, cursor), space, style);
        int lastPage = value.length() - handler.trimToWidthBackwards(value, space, style).length();
        first = MathHelper.clamp(first, cursor - before.length(), Math.min(cursor, lastPage));
        if (first > 0 && first < value.length() && Character.isLowSurrogate(value.charAt(first))) {
            first++;
        }
        return handler.trimToWidth(value.substring(first), space, style);
    }

    @Override public void onClick(double mouseX, double mouseY) {
        String shown = visibleText();
        int pixel = Math.max(0, MathHelper.floor(mouseX) - getX());
        setCursor(first + renderer.getTextHandler().getTrimmedLength(shown, pixel, style), false);
        blink = 0;
    }

    private int pixel(String shown, int index) {
        int count = MathHelper.clamp(index - first, 0, shown.length());
        return getX() + renderer.getWidth(FamilyUi.text(shown.substring(0, count)));
    }

    @Override public void renderWidget(DrawContext dc, int mouseX, int mouseY, float delta) {
        String shown = visibleText();
        int x = getX(), y = getY(), caret = pixel(shown, getCursor());
        if (isFocused() && anchor != getCursor()) {
            int other = pixel(shown, anchor);
            dc.fill(Math.min(caret, other), y - 1, Math.max(caret, other), y + 10, 0x806c613b);
        }
        if (!isFocused() && getText().isEmpty()) {
            dc.drawText(renderer, FamilyUi.fit(hint.getString(), getInnerWidth()), x, y + 3,
                    0xffc9c3b6, false);
        } else {
            dc.drawText(renderer, FamilyUi.text(shown), x, y + 3, FamilyUi.IVORY, false);
        }
        if (isFocused() && (blink / 6) % 2 == 0)
            dc.fill(caret, y - 1, caret + 1, y + 10, FamilyUi.FOCUS);
    }
}
