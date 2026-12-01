package org.dawnoftime.onceuponatown.client.gui.tooltip;

import net.minecraft.world.inventory.tooltip.TooltipComponent;
import org.dawnoftime.onceuponatown.town.Town;

public record MedalTooltip(Town.MedalSnapshot medal) implements TooltipComponent {}
