package io.github.hiveko.atmospheretweaks;

import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;

/** Let Minecraft decide when the focused slider accepts keys. Only change the size of an accepted step. */
abstract class AmountSlider extends AbstractSliderButton {
    protected boolean keyboard;

    AmountSlider(int width, double initial) {
        super(0, 0, width, 20, Component.empty(), initial);
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        keyboard = true;
        try {
            return super.keyPressed(event);
        } finally {
            keyboard = false;
        }
    }
}
