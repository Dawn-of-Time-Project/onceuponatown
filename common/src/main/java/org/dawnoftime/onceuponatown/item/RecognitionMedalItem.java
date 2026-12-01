package org.dawnoftime.onceuponatown.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.dawnoftime.onceuponatown.client.gui.tooltip.MedalTooltip;
import org.dawnoftime.onceuponatown.town.Town;

import java.util.List;
import java.util.Optional;

public class RecognitionMedalItem extends Item {

    public RecognitionMedalItem(Properties props) {
        super(props);
    }

    @Override
    public Rarity getRarity(ItemStack stack) {
        return Rarity.UNCOMMON;
    }

    public static void write(ItemStack stack, Town.MedalSnapshot medal) {
        stack.setTag(medal.toNbt());
    }

    public static Town.MedalSnapshot read(ItemStack stack) {
        return Town.MedalSnapshot.fromNbt(stack.getOrCreateTag());
    }

    public static String readNamespace(ItemStack stack) {
        if (!stack.hasTag()) return "";
        return stack.getOrCreateTag().getString("CultureNamespace");
    }

    @Override
    public Optional<TooltipComponent> getTooltipImage(ItemStack stack) {
        if (readNamespace(stack).isEmpty()) return Optional.empty();
        return Optional.of(new MedalTooltip(read(stack)));
    }

    // The medal content is drawn by getTooltipImage, only the lines below it are added here.
    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        if (readNamespace(stack).isEmpty()) {
            tooltip.add(Component.translatable("onceuponatown.tooltip.medal.empty")
                .withStyle(ChatFormatting.WHITE));
            return;
        }
        appendFooter(read(stack), tooltip);
    }

    protected void appendFooter(Town.MedalSnapshot medal, List<Component> tooltip) {
        tooltip.add(Component.translatable("onceuponatown.tooltip.medal.deposit_hint")
            .withStyle(ChatFormatting.GRAY));
    }
}
