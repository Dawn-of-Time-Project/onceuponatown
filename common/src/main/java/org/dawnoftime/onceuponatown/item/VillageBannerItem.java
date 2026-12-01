package org.dawnoftime.onceuponatown.item;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import org.dawnoftime.onceuponatown.building.schematic.ConnectorReader;
import org.dawnoftime.onceuponatown.building.schematic.SchematicBounds;
import org.dawnoftime.onceuponatown.building.schematic.SchematicPlacer;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.town.BuildingDef;
import org.dawnoftime.onceuponatown.town.LevelTowns;
import org.dawnoftime.onceuponatown.town.Town;
import org.dawnoftime.onceuponatown.town.TownFactory;

import java.util.List;

public class VillageBannerItem extends RecognitionMedalItem {

    public VillageBannerItem(Properties props) {
        super(props);
    }

    @Override
    protected void appendFooter(Town.MedalSnapshot medal, List<Component> tooltip) {
        tooltip.add(Component.translatable("onceuponatown.tooltip.village_banner.weight",
                medal.baseWeight() + medal.weight())
            .withStyle(ChatFormatting.WHITE));
        tooltip.add(Component.translatable("onceuponatown.tooltip.village_banner.place_hint")
            .withStyle(ChatFormatting.GRAY));
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        if (!ctx.isSecondaryUseActive()) return InteractionResult.PASS;

        ItemStack stack = ctx.getItemInHand();
        ServerLevel serverLevel = (ServerLevel) level;

        BuildingDef def = BuildingDataHandler.get(read(stack).starterBuildingId()).orElse(null);
        if (def == null) return InteractionResult.FAIL;

        BlockPos origin = ctx.getClickedPos();
        Rotation rotation = Rotation.values()[serverLevel.random.nextInt(4)];
        if (!SchematicPlacer.place(serverLevel, origin, def.nbt, rotation)) return InteractionResult.FAIL;

        TownFactory.FoundedTown founded = TownFactory.create(serverLevel, List.of(new TownFactory.Piece(
            def.nbt, origin, rotation,
            SchematicBounds.computeBoundingBox(serverLevel, origin, def.nbt, rotation).orElse(null),
            ConnectorReader.readEntryJigsawPos(serverLevel, origin, def.nbt, rotation))));
        if (founded == null) return InteractionResult.FAIL;

        Town town = founded.town();
        town.foundFromMedal(RecognitionMedalItem.read(stack));

        LevelTowns.get(serverLevel).registerTown(founded.anchorPos(), town);

        stack.shrink(1);
        return InteractionResult.CONSUME;
    }
}
