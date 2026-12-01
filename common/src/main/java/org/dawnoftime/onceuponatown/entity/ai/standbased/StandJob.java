package org.dawnoftime.onceuponatown.entity.ai.standbased;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.dawnoftime.onceuponatown.datapack.StandConfigDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.shared.StandJobConfig;
import org.dawnoftime.onceuponatown.entity.ai.shared.TradeSettings;
import org.dawnoftime.onceuponatown.town.StandSlot;
import org.dawnoftime.onceuponatown.town.Town;
import org.jetbrains.annotations.Nullable;

// Generic stand job (miner, toolsmith...). Everything that differs between two jobs of this type comes from its json.
public class StandJob extends AbstractStandBasedJob {

    private final String jobId;
    private int animCounter = 0;
    private int animDelayTarget = 20;

    public StandJob(Npc npc, String jobId) {
        super(npc);
        this.jobId = jobId;
    }

    @Override public String getJobId() { return jobId; }

    private @Nullable StandConfigDataHandler.Config config() {
        return StandConfigDataHandler.get(jobId);
    }

    @Override
    protected @Nullable StandJobConfig resolveConfig() {
        return config();
    }

    @Override
    protected TradeSettings tradeSettings() {
        StandConfigDataHandler.Config cfg = config();
        return cfg == null ? TradeSettings.NONE : cfg.trade;
    }

    // Re-equip and reset animation on every arrival, covering fresh claims, post-eat and post-sleep returns.
    @Override
    protected void onArrivalAtStand() {
        animCounter = 0;
        recomputeDelay();
        equip();
    }

    @Override
    protected void tickAtWork(Town town, StandJobConfig cfg) {
        npc.getNavigation().stop();
        if (!npc.isLookingAtPlayer() && heldSlot != null) {
            BlockPos target = heldSlot.associatedBlockPos != null ? heldSlot.associatedBlockPos : heldSlot.position;
            npc.getLookControl().setLookAt(target.getX() + 0.5, target.getY() + 0.5, target.getZ() + 0.5, 10f, 10f);
        }
        animCounter++;
        if (animCounter >= animDelayTarget) {
            animCounter = 0;
            recomputeDelay();
            npc.swing(InteractionHand.MAIN_HAND);
            npc.notifyBlockPlaced();
        }
    }

    private void recomputeDelay() {
        StandConfigDataHandler.Config cfg = config();
        if (cfg == null) { animDelayTarget = 20; return; }
        animDelayTarget = randomDelayTicks(cfg.workSpeedMin, cfg.workSpeedMax);
    }

    // The tool of the stand wins, the tool of the job is the fallback.
    private void equip() {
        StandSlot slot = heldSlot;
        String toolId = slot != null && slot.toolItem != null ? slot.toolItem : null;
        if (toolId == null) {
            StandConfigDataHandler.Config cfg = config();
            toolId = cfg != null ? cfg.tool : null;
        }
        if (toolId == null) return;
        BuiltInRegistries.ITEM.getOptional(new ResourceLocation(toolId))
            .ifPresent(item -> npc.holdInMainHand(new ItemStack(item)));
    }
}
