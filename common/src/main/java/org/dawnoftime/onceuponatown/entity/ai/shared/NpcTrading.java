package org.dawnoftime.onceuponatown.entity.ai.shared;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.dawnoftime.onceuponatown.datapack.BuildingDataHandler;
import org.dawnoftime.onceuponatown.datapack.TradePriceDataHandler;
import org.dawnoftime.onceuponatown.entity.ai.AbstractNpcJob;
import org.dawnoftime.onceuponatown.entity.ai.merchant.SimpleTownMerchant;
import org.dawnoftime.onceuponatown.item.CommerceContractItem;
import org.dawnoftime.onceuponatown.registry.ItemRegistry;
import org.dawnoftime.onceuponatown.town.BuildingDef;
import org.dawnoftime.onceuponatown.town.ContractEntry;
import org.dawnoftime.onceuponatown.town.LevelTowns;
import org.dawnoftime.onceuponatown.town.PlacedBuilding;
import org.dawnoftime.onceuponatown.town.ProductionEntry;
import org.dawnoftime.onceuponatown.town.Town;
import org.dawnoftime.onceuponatown.town.TownInventory;
import org.dawnoftime.onceuponatown.town.TransformationRecipe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Trading capability of the NPC jobs: the offers and the contract. A job only declares its TradeSettings.
public final class NpcTrading {

    private NpcTrading() {}

    // Opens the trade screen. Returns false when the NPC has nothing to trade.
    public static boolean open(Player player, ServerLevel level, Town town, Component title, TradeSettings trade) {
        Set<Item> filter = null;
        if (trade.scope() == TradeSettings.Scope.BUILDING) {
            if (trade.productionBuildings().isEmpty()) return false;
            filter = collectProductionItems(town, trade.productionBuildings());
            if (filter.isEmpty()) return false;
        }

        MerchantOffers offers = buildMarketOffers(town, filter);
        if (trade.sellsContracts()) addContractOffer(offers, town);

        Runnable markDirty = () -> LevelTowns.get(level).markDirty();
        SimpleTownMerchant merchant = new SimpleTownMerchant(offers, town, markDirty);
        merchant.setTradingPlayer(player);
        merchant.openTradingScreen(player, title, 1);
        return true;
    }

    private static Set<Item> collectProductionItems(Town town, List<String> buildingDefIds) {
        Set<Item> items = new HashSet<>();
        for (PlacedBuilding placed : town.getBuildings()) {
            if (!buildingDefIds.contains(placed.defId)) continue;
            BuildingDef def = BuildingDataHandler.get(placed.defId).orElse(null);
            if (def == null) continue;
            int level = placed.getUpgradeLevel();
            for (ProductionEntry entry : def.resolveAtLevel(level).production()) {
                items.add(entry.item());
            }
            if (def.isTransformer()) {
                for (TransformationRecipe recipe : def.transformations) {
                    if (recipe.isActive(level)) items.add(recipe.outputItem());
                }
            }
        }
        return items;
    }

    // Stats of every building of the village at its level. Their trade bonuses all add up.
    private static List<BuildingDef.ResolvedBuildingStats> buildingStats(Town town) {
        return town.getBuildings().stream()
            .flatMap(b -> BuildingDataHandler.get(b.defId).stream()
                .map(def -> def.resolveAtLevel(b.getUpgradeLevel())))
            .toList();
    }

    private static MerchantOffers buildMarketOffers(Town town, Set<Item> filter) {
        int tradeSlots = TradePriceDataHandler.getBaseTradeSlots(town.getCultureNamespace());
        float priceDiscount = 0f;
        for (BuildingDef.ResolvedBuildingStats stats : buildingStats(town)) {
            tradeSlots += stats.tradeSlotsAdd();
            priceDiscount += stats.priceDiscountAdd();
        }

        TownInventory inv = town.getTownInventory();
        Set<Item> pricedItems = TradePriceDataHandler.getAllPricedItems(town.getCultureNamespace());

        List<Item> sellCandidates = new ArrayList<>();
        for (Item item : pricedItems) {
            if (filter != null && !filter.contains(item)) continue;
            int qty = Math.max(1, TradePriceDataHandler.getQuantity(town.getCultureNamespace(), item));
            if (inv.getStock(item) >= qty) sellCandidates.add(item);
        }
        Collections.shuffle(sellCandidates);

        Set<Item> selectedSell = new HashSet<>();
        MerchantOffers offers = new MerchantOffers();
        int n = 0;
        for (Item item : sellCandidates) {
            if (n >= tradeSlots) break;
            int rawPrice = TradePriceDataHandler.getBuyPrice(town.getCultureNamespace(), item);
            int buyPrice = Math.max(1, (int)(rawPrice * (1f - priceDiscount)));
            int qty = Math.max(1, TradePriceDataHandler.getQuantity(town.getCultureNamespace(), item));
            int maxUses = Math.min(inv.getStock(item) / qty, 999);
            if (maxUses <= 0) continue;
            offers.add(new MerchantOffer(
                new ItemStack(Items.EMERALD, buyPrice),
                new ItemStack(item, qty),
                maxUses, 0, 0f
            ));
            selectedSell.add(item);
            n++;
        }

        Set<Item> accepted = town.buildAcceptedItemSet();
        List<Item> buyCandidates = new ArrayList<>();
        for (Item item : pricedItems) {
            if (filter != null && !filter.contains(item)) continue;
            if (!accepted.contains(item)) continue;
            if (selectedSell.contains(item)) continue;
            int qty = Math.max(1, TradePriceDataHandler.getQuantity(town.getCultureNamespace(), item));
            int maxStock = inv.getMaxStock(item);
            int room = (maxStock == 0 ? 999 : maxStock) - inv.getStock(item);
            if (room >= qty) buyCandidates.add(item);
        }
        Collections.shuffle(buyCandidates);

        n = 0;
        for (Item item : buyCandidates) {
            if (n >= tradeSlots) break;
            int rawPrice = TradePriceDataHandler.getSellPrice(town.getCultureNamespace(), item);
            int sellPrice = Math.max(1, (int)(rawPrice * (1f + priceDiscount)));
            int qty = Math.max(1, TradePriceDataHandler.getQuantity(town.getCultureNamespace(), item));
            int maxStock = inv.getMaxStock(item);
            int room = (maxStock == 0 ? 999 : maxStock) - inv.getStock(item);
            int maxUses = Math.min(room / qty, 999);
            if (maxUses <= 0) continue;
            offers.add(new MerchantOffer(
                new ItemStack(item, qty),
                new ItemStack(Items.EMERALD, sellPrice),
                maxUses, 0, 0f
            ));
            n++;
        }

        return offers;
    }

    private static void addContractOffer(MerchantOffers offers, Town town) {
        int price = TradePriceDataHandler.getContractPrice(town.getCultureNamespace());
        if (price <= 0) return;
        float contractRatio = TradePriceDataHandler.getBaseContractRatio(town.getCultureNamespace());
        for (BuildingDef.ResolvedBuildingStats stats : buildingStats(town)) contractRatio += stats.contractRatioAdd();
        List<ContractEntry> snapshot = snapshotProduction(town, contractRatio);
        if (snapshot.isEmpty()) return;
        ItemStack contractStack = new ItemStack(ItemRegistry.COMMERCE_CONTRACT);
        CommerceContractItem.writeEntries(contractStack, snapshot);
        offers.add(new MerchantOffer(
            new ItemStack(Items.EMERALD, price),
            contractStack,
            Integer.MAX_VALUE,
            0,
            1.0f
        ));
    }

    private static List<ContractEntry> snapshotProduction(Town town, double contractRatio) {
        int dayTicks = AbstractNpcJob.DAY_TICKS;
        Map<Item, Double> perDay = new HashMap<>();

        for (PlacedBuilding building : town.getBuildings()) {
            BuildingDef def = BuildingDataHandler.get(building.getDefId()).orElse(null);
            if (def == null) continue;
            BuildingDef.ResolvedBuildingStats stats = def.resolveAtLevel(building.getUpgradeLevel());

            for (ProductionEntry entry : stats.production()) {
                if (entry.everyTicks() <= 0) continue;
                perDay.merge(entry.item(), entry.amount() * (dayTicks / stats.effectiveEveryTicks(entry)), Double::sum);
            }

            if (def.isTransformer() && def.transformEveryTicks > 0) {
                for (TransformationRecipe recipe : def.transformations) {
                    if (!recipe.isActive(building.getUpgradeLevel())) continue;
                    perDay.merge(recipe.outputItem(), recipe.outputAmount() * (dayTicks / (double) def.transformEveryTicks), Double::sum);
                }
            }
        }

        List<ContractEntry> result = new ArrayList<>();
        for (Map.Entry<Item, Double> e : perDay.entrySet()) {
            int contractAmount = (int) Math.floor(e.getValue() * contractRatio);
            if (contractAmount <= 0) continue;
            result.add(new ContractEntry(e.getKey(), contractAmount, dayTicks));
        }
        return result;
    }
}
