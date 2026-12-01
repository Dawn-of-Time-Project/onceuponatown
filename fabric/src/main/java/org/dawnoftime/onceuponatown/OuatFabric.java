package org.dawnoftime.onceuponatown;

import org.dawnoftime.onceuponatown.datapack.FeatureGateDataHandler;
import org.dawnoftime.onceuponatown.datapack.JobClothesDataHandler;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.screenhandler.v1.ScreenHandlerRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import org.dawnoftime.onceuponatown.command.TownCommand;
import org.dawnoftime.onceuponatown.datapack.BeekeeperConfigDataHandler;
import org.dawnoftime.onceuponatown.datapack.MerchantConfigDataHandler;
import org.dawnoftime.onceuponatown.datapack.BuilderConfigDataHandler;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.datapack.LumberjackConfigDataHandler;
import org.dawnoftime.onceuponatown.entity.ai.NpcJobRegistry;
import org.dawnoftime.onceuponatown.datapack.BreederConfigDataHandler;
import org.dawnoftime.onceuponatown.datapack.FarmerConfigDataHandler;
import org.dawnoftime.onceuponatown.datapack.BuildingListDataHandler;
import org.dawnoftime.onceuponatown.datapack.EraTransitionDataHandler;
import org.dawnoftime.onceuponatown.datapack.FoodListDataHandler;
import org.dawnoftime.onceuponatown.datapack.QuestDataHandler;
import org.dawnoftime.onceuponatown.datapack.TradePriceDataHandler;
import org.dawnoftime.onceuponatown.building.schematic.ConnectorReader;
import org.dawnoftime.onceuponatown.entity.Npc;

import org.dawnoftime.onceuponatown.network.C2SSelectEraPathPacket;
import org.dawnoftime.onceuponatown.network.C2SBuyPacket;
import org.dawnoftime.onceuponatown.network.C2SCancelContractPacket;
import org.dawnoftime.onceuponatown.network.C2SDepositPacket;
import org.dawnoftime.onceuponatown.network.C2SContributeQuestPacket;
import org.dawnoftime.onceuponatown.network.C2SVerifyClearancePacket;
import org.dawnoftime.onceuponatown.network.C2SQueueBuildingPacket;
import org.dawnoftime.onceuponatown.network.C2SRemoveQueuedBuildingPacket;
import org.dawnoftime.onceuponatown.network.C2SRequestNbtPacket;
import org.dawnoftime.onceuponatown.network.C2SRequestStockPacket;
import org.dawnoftime.onceuponatown.network.C2SToggleChatBroadcastPacket;
import org.dawnoftime.onceuponatown.network.C2SToggleAutoUpgradePacket;
import org.dawnoftime.onceuponatown.network.C2SCycleBuildPriorityPacket;
import org.dawnoftime.onceuponatown.network.C2SUpgradeBuildingPacket;
import org.dawnoftime.onceuponatown.network.C2SClaimMedalPacket;
import org.dawnoftime.onceuponatown.network.C2SRepairBuildingPacket;
import org.dawnoftime.onceuponatown.network.C2SDemolishBuildingPacket;
import org.dawnoftime.onceuponatown.network.S2CBuildingDefsPacket;
import org.dawnoftime.onceuponatown.network.S2CBuildingListPacket;
import org.dawnoftime.onceuponatown.network.S2CCitizenUpdatePacket;
import org.dawnoftime.onceuponatown.network.S2CLogEntryPacket;
import org.dawnoftime.onceuponatown.network.S2CEraUpdatePacket;
import org.dawnoftime.onceuponatown.network.S2CNbtStructurePacket;
import org.dawnoftime.onceuponatown.network.S2CQuestUpdatePacket;
import org.dawnoftime.onceuponatown.network.S2CStockUpdatePacket;
import org.dawnoftime.onceuponatown.registry.BlockRegistry;
import org.dawnoftime.onceuponatown.network.NetworkHelper;
import org.dawnoftime.onceuponatown.network.S2CTownHubPacket;
import org.dawnoftime.onceuponatown.registry.EntityRegistry;
import org.dawnoftime.onceuponatown.registry.ItemRegistry;
import org.dawnoftime.onceuponatown.registry.MenuRegistry;
import org.dawnoftime.onceuponatown.screen.TownHubMenu;
import org.dawnoftime.onceuponatown.tick.TickScheduler;

public class OuatFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        Ouat.init();
        MenuRegistry.TOWN_HUB = ScreenHandlerRegistry.registerSimple(
            Ouat.modResource("town_hub"),
            (syncId, inv) -> new TownHubMenu(syncId, inv)
        );
        ItemRegistry.TOWN_ANCHOR = Registry.register(BuiltInRegistries.ITEM,
            Ouat.modResource("town_anchor"),
            new BlockItem(BlockRegistry.TOWN_ANCHOR, new net.minecraft.world.item.Item.Properties()));
        ItemRegistry.COMMERCE_CONTRACT = Registry.register(BuiltInRegistries.ITEM,
            Ouat.modResource("commerce_contract"),
            new org.dawnoftime.onceuponatown.item.CommerceContractItem(new net.minecraft.world.item.Item.Properties().stacksTo(1)));
        ItemRegistry.RECOGNITION_MEDAL = Registry.register(BuiltInRegistries.ITEM,
            Ouat.modResource("recognition_medal"),
            new org.dawnoftime.onceuponatown.item.RecognitionMedalItem(new net.minecraft.world.item.Item.Properties().stacksTo(1)));
        ItemRegistry.VILLAGE_BANNER = Registry.register(BuiltInRegistries.ITEM,
            Ouat.modResource("village_banner"),
            new org.dawnoftime.onceuponatown.item.VillageBannerItem(new net.minecraft.world.item.Item.Properties().stacksTo(1)));
        Registry.register(BuiltInRegistries.RECIPE_SERIALIZER,
            Ouat.modResource("village_banner_crafting"),
            org.dawnoftime.onceuponatown.recipe.VillageBannerRecipe.SERIALIZER);
        FabricDefaultAttributeRegistry.register(EntityRegistry.NPC, Npc.createAttributes());
        CommandRegistrationCallback.EVENT.register((dispatcher, context, env) ->
            TownCommand.register(dispatcher, context));
        ServerLifecycleEvents.SERVER_STARTING.register(server -> ConnectorReader.clearCache());
        ServerLifecycleEvents.SERVER_STARTING.register(NpcJobRegistry::reload);
        ServerLifecycleEvents.SERVER_STARTING.register(BuildingDataHandler::reload);
        ServerLifecycleEvents.SERVER_STARTING.register(BuildingListDataHandler::reload);
        ServerLifecycleEvents.SERVER_STARTING.register(EraTransitionDataHandler::reload);
        ServerLifecycleEvents.SERVER_STARTING.register(FoodListDataHandler::reload);
        ServerLifecycleEvents.SERVER_STARTING.register(QuestDataHandler::reload);
        ServerLifecycleEvents.SERVER_STARTING.register(TradePriceDataHandler::reload);
        ServerLifecycleEvents.SERVER_STARTING.register(JobClothesDataHandler::reload);
        ServerLifecycleEvents.SERVER_STARTING.register(FeatureGateDataHandler::reload);
        ServerTickEvents.END_SERVER_TICK.register(TickScheduler::tick);
        NetworkHelper.sendTownHubPacket = (player, data) -> {
            var buf = PacketByteBufs.create();
            new S2CTownHubPacket(data).encode(buf);
            ServerPlayNetworking.send(player, S2CTownHubPacket.ID, buf);
        };
        ServerPlayNetworking.registerGlobalReceiver(C2SQueueBuildingPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SQueueBuildingPacket packet = C2SQueueBuildingPacket.decode(buf);
                server.execute(() -> C2SQueueBuildingPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SRemoveQueuedBuildingPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SRemoveQueuedBuildingPacket packet = C2SRemoveQueuedBuildingPacket.decode(buf);
                server.execute(() -> C2SRemoveQueuedBuildingPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SUpgradeBuildingPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SUpgradeBuildingPacket packet = C2SUpgradeBuildingPacket.decode(buf);
                server.execute(() -> C2SUpgradeBuildingPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SRepairBuildingPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SRepairBuildingPacket packet = C2SRepairBuildingPacket.decode(buf);
                server.execute(() -> C2SRepairBuildingPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SDemolishBuildingPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SDemolishBuildingPacket packet = C2SDemolishBuildingPacket.decode(buf);
                server.execute(() -> C2SDemolishBuildingPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SDepositPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SDepositPacket packet = C2SDepositPacket.decode(buf);
                server.execute(() -> C2SDepositPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SClaimMedalPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SClaimMedalPacket packet = C2SClaimMedalPacket.decode(buf);
                server.execute(() -> C2SClaimMedalPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SCancelContractPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SCancelContractPacket packet = C2SCancelContractPacket.decode(buf);
                server.execute(() -> C2SCancelContractPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SContributeQuestPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SContributeQuestPacket packet = C2SContributeQuestPacket.decode(buf);
                server.execute(() -> C2SContributeQuestPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SVerifyClearancePacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SVerifyClearancePacket packet = C2SVerifyClearancePacket.decode(buf);
                server.execute(() -> C2SVerifyClearancePacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SSelectEraPathPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SSelectEraPathPacket packet = C2SSelectEraPathPacket.decode(buf);
                server.execute(() -> C2SSelectEraPathPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SRequestStockPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SRequestStockPacket packet = C2SRequestStockPacket.decode(buf);
                server.execute(() -> C2SRequestStockPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SBuyPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SBuyPacket packet = C2SBuyPacket.decode(buf);
                server.execute(() -> C2SBuyPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SToggleChatBroadcastPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SToggleChatBroadcastPacket packet = C2SToggleChatBroadcastPacket.decode(buf);
                server.execute(() -> C2SToggleChatBroadcastPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SToggleAutoUpgradePacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SToggleAutoUpgradePacket packet = C2SToggleAutoUpgradePacket.decode(buf);
                server.execute(() -> C2SToggleAutoUpgradePacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SCycleBuildPriorityPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SCycleBuildPriorityPacket packet = C2SCycleBuildPriorityPacket.decode(buf);
                server.execute(() -> C2SCycleBuildPriorityPacket.Handler.handle(packet, player));
            });
        ServerPlayNetworking.registerGlobalReceiver(C2SRequestNbtPacket.ID,
            (server, player, handler, buf, responseSender) -> {
                C2SRequestNbtPacket packet = C2SRequestNbtPacket.decode(buf);
                server.execute(() -> C2SRequestNbtPacket.Handler.handle(packet, player));
            });
        NetworkHelper.sendBuildingDefsPacket = (player, data) -> {
            var buf = PacketByteBufs.create();
            new S2CBuildingDefsPacket(data).encode(buf);
            ServerPlayNetworking.send(player, S2CBuildingDefsPacket.ID, buf);
        };
        NetworkHelper.sendStockUpdatePacket = (player, data) -> {
            var buf = PacketByteBufs.create();
            new S2CStockUpdatePacket(data).encode(buf);
            ServerPlayNetworking.send(player, S2CStockUpdatePacket.ID, buf);
        };
        NetworkHelper.sendBuildingListPacket = (player, data) -> {
            var buf = PacketByteBufs.create();
            new S2CBuildingListPacket(data).encode(buf);
            ServerPlayNetworking.send(player, S2CBuildingListPacket.ID, buf);
        };
        NetworkHelper.sendQuestUpdatePacket = (player, data) -> {
            var buf = PacketByteBufs.create();
            new S2CQuestUpdatePacket(data).encode(buf);
            ServerPlayNetworking.send(player, S2CQuestUpdatePacket.ID, buf);
        };
        NetworkHelper.sendEraUpdatePacket = (player, data) -> {
            var buf = PacketByteBufs.create();
            new S2CEraUpdatePacket(data).encode(buf);
            ServerPlayNetworking.send(player, S2CEraUpdatePacket.ID, buf);
        };
        NetworkHelper.sendCitizenUpdatePacket = (player, data) -> {
            var buf = PacketByteBufs.create();
            new S2CCitizenUpdatePacket(data).encode(buf);
            ServerPlayNetworking.send(player, S2CCitizenUpdatePacket.ID, buf);
        };
        NetworkHelper.sendLogEntryPacket = (player, data) -> {
            var buf = PacketByteBufs.create();
            new S2CLogEntryPacket(data).encode(buf);
            ServerPlayNetworking.send(player, S2CLogEntryPacket.ID, buf);
        };
        NetworkHelper.sendNbtStructurePacket = (player, data) -> {
            var buf = PacketByteBufs.create();
            S2CNbtStructurePacket.fromData(data).encode(buf);
            ServerPlayNetworking.send(player, S2CNbtStructurePacket.ID, buf);
        };
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            var buf = PacketByteBufs.create();
            new S2CBuildingDefsPacket(BuildingDataHandler.buildDefsPacketData()).encode(buf);
            ServerPlayNetworking.send(handler.getPlayer(), S2CBuildingDefsPacket.ID, buf);
        });
    }
}
