package org.dawnoftime.onceuponatown.network;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.dawnoftime.onceuponatown.Ouat;
import org.dawnoftime.onceuponatown.PlayerItems;
import org.dawnoftime.onceuponatown.blockentity.TownAnchorBlockEntity;
import org.dawnoftime.onceuponatown.datapack.TradePriceDataHandler;
import org.dawnoftime.onceuponatown.item.CommerceContractItem;
import org.dawnoftime.onceuponatown.item.RecognitionMedalItem;
import org.dawnoftime.onceuponatown.progress.PlayerProgress;
import org.dawnoftime.onceuponatown.registry.ItemRegistry;
import org.dawnoftime.onceuponatown.screen.TownHubMenu;
import org.dawnoftime.onceuponatown.town.ContractEntry;
import org.dawnoftime.onceuponatown.town.LevelTowns;
import org.dawnoftime.onceuponatown.town.Town;

import java.util.List;
import java.util.Set;

public record C2SDepositPacket(BlockPos anchorPos) {
    public static final ResourceLocation ID = Ouat.modResource("c2s_deposit");

    public static C2SDepositPacket decode(FriendlyByteBuf buf) {
        return new C2SDepositPacket(buf.readBlockPos());
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeBlockPos(anchorPos);
    }

    public static class Handler {
        public static void handle(C2SDepositPacket packet, ServerPlayer player) {
            ServerLevel level = (ServerLevel) player.level();
            if (!(level.getBlockEntity(packet.anchorPos()) instanceof TownAnchorBlockEntity)) return;
            if (!(player.containerMenu instanceof TownHubMenu menu)) return;

            Town town = LevelTowns.get(level).getTownAt(packet.anchorPos()).orElse(null);
            if (town == null) return;
            Set<Item> productionItems = town.buildAcceptedItemSet();
            SimpleContainer deposit = menu.getDepositContainer();

            // Contract deposit: consume the item and activate virtual production for this village.
            for (int i = 0; i < deposit.getContainerSize(); i++) {
                ItemStack stack = deposit.getItem(i);
                if (stack.getItem() != ItemRegistry.COMMERCE_CONTRACT) continue;
                if (town.getActiveContract() != null) continue;
                List<ContractEntry> entries = CommerceContractItem.readEntries(stack);
                if (entries.isEmpty()) continue;

                town.setActiveContract(entries);
                deposit.setItem(i, ItemStack.EMPTY);
                LevelTowns.get(level).markDirty();
                NetworkHelper.sendStockUpdatePacket.accept(player, town.getStockUpdateData(packet.anchorPos()));
            }

            // Recognition Medal deposit: buildings and weight from another village of the same culture.
            for (int i = 0; i < deposit.getContainerSize(); i++) {
                ItemStack stack = deposit.getItem(i);
                if (stack.isEmpty() || stack.getItem() != ItemRegistry.RECOGNITION_MEDAL) continue;
                if (town.isMedalReceived()) continue;
                if (!RecognitionMedalItem.readNamespace(stack).equals(town.getCultureNamespace())) continue;
                town.receiveMedal(RecognitionMedalItem.read(stack));
                deposit.setItem(i, ItemStack.EMPTY);
                LevelTowns.get(level).markDirty();
                CompoundTag hubData = town.getHubData(packet.anchorPos(), level);
                PlayerProgress.recordVisit(player, town, hubData);
                NetworkHelper.sendTownHubPacket.accept(player, hubData);
                break;
            }

            boolean changed = false;
            int totalEmeralds = 0;
            for (int i = 0; i < deposit.getContainerSize(); i++) {
                ItemStack stack = deposit.getItem(i);
                if (stack.isEmpty()) continue;
                Item item = stack.getItem();
                if (!productionItems.contains(item)) continue;

                int count    = stack.getCount();
                int accepted = town.tryAddToStockUnchecked(item, count);
                if (accepted <= 0) continue;

                changed = true;
                int sellPrice = TradePriceDataHandler.getSellPrice(town.getCultureNamespace(), item);
                int quantity  = TradePriceDataHandler.getQuantity(town.getCultureNamespace(), item);
                if (sellPrice > 0) totalEmeralds += sellPrice * (accepted / quantity);

                int rejected = count - accepted;
                deposit.setItem(i, rejected > 0 ? new ItemStack(item, rejected) : ItemStack.EMPTY);
            }

            if (changed) {
                if (!town.isPlayerControlled()) {
                    PlayerItems.give(player, Items.EMERALD, totalEmeralds);
                }

                LevelTowns.get(level).markDirty();
                NetworkHelper.sendStockUpdatePacket.accept(player, town.getStockUpdateData(packet.anchorPos()));
            }
        }
    }
}
