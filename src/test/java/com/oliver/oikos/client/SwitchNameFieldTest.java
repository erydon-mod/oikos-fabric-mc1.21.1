package com.oliver.oikos.client;

import com.oliver.oikos.options.FamilyUi;
import net.minecraft.client.font.TextHandler;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.text.Style;
import net.minecraft.util.Identifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SwitchNameFieldTest {
    // The surrounding pack deliberately measures every character as one pixel.
    private static SwitchNameField field(int width) {
        var font = Identifier.of("oikos", "cinzel");
        var renderer = new TextRenderer(id -> { throw new AssertionError(id); }, false) {
            private final TextHandler metrics = new TextHandler((ch, style) ->
                    style.getFont().equals(font) ? (ch == 'W' ? 8 : 4) : 1);

            @Override public TextHandler getTextHandler() { return metrics; }
            @Override public String trimToWidth(String text, int width) {
                return metrics.trimToWidth(text, width, Style.EMPTY);
            }
            @Override public String trimToWidth(String text, int width, boolean backwards) {
                return backwards ? metrics.trimToWidthBackwards(text, width, Style.EMPTY)
                        : trimToWidth(text, width);
            }
        };
        return new SwitchNameField(renderer, 12, 20, width, FamilyUi.text("Switch"), FamilyUi.text("Name"));
    }

    @Test void clickUsesTheDisplayedCinzelWidths() {
        var field = field(100);
        field.setText("West hall");
        field.onClick(12 + 7, 23);
        assertEquals(0, field.getCursor());
        field.onClick(12 + 13, 23);
        assertEquals(2, field.getCursor());
    }

    @Test void horizontalScrollAndSelectionUseTheSameFont() {
        var field = field(17);
        field.setText("ABCDEF");
        field.onClick(12, 23);
        assertEquals(2, field.getCursor());
        field.setSelectionEnd(5);
        assertEquals("CDE", field.getSelectedText());
        field.write("W");
        assertEquals("ABWF", field.getText());
        field.setCursorToStart(false);
        field.onClick(12 + 8, 23);
        assertEquals(2, field.getCursor());
    }
}
