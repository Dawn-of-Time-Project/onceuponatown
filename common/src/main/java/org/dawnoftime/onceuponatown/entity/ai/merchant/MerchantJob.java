package org.dawnoftime.onceuponatown.entity.ai.merchant;

import net.minecraft.core.BlockPos;
import org.dawnoftime.onceuponatown.datapack.MerchantConfigDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.standbased.AbstractStandBasedJob;
import org.dawnoftime.onceuponatown.entity.ai.shared.StandJobConfig;
import org.dawnoftime.onceuponatown.entity.ai.shared.TradeSettings;
import org.dawnoftime.onceuponatown.town.Town;
import org.jetbrains.annotations.Nullable;

public class MerchantJob extends AbstractStandBasedJob {

    private final String jobId;

    public MerchantJob(Npc npc, String jobId) {
        super(npc);
        this.jobId = jobId;
    }

    @Override public String getJobId() { return jobId; }

    @Override
    protected TradeSettings tradeSettings() {
        MerchantConfigDataHandler.Config cfg = MerchantConfigDataHandler.get(jobId);
        return cfg == null ? TradeSettings.NONE : cfg.trade;
    }

    @Override
    protected @Nullable StandJobConfig resolveConfig() {
        return MerchantConfigDataHandler.get(jobId);
    }

    // Merchant releases its stand before eating and on RESYNC (both are the defaults in AbstractStandBasedJob).

    @Override
    protected void tickAtWork(Town town, StandJobConfig cfg) {
        if (!npc.isLookingAtPlayer() && heldSlot != null) {
            BlockPos target = heldSlot.associatedBlockPos != null ? heldSlot.associatedBlockPos : heldSlot.position;
            npc.getLookControl().setLookAt(target.getX() + 0.5, target.getY() + 0.5, target.getZ() + 0.5, 10f, 10f);
        }
    }
}
