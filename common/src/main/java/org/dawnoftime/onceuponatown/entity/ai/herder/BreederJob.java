package org.dawnoftime.onceuponatown.entity.ai.herder;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Shearable;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.dawnoftime.onceuponatown.datapack.BreederConfigDataHandler;
import org.dawnoftime.onceuponatown.entity.Npc;
import org.dawnoftime.onceuponatown.entity.ai.ActivityDef;
import org.dawnoftime.onceuponatown.entity.ai.shared.TradeSettings;
import org.dawnoftime.onceuponatown.entity.ai.work.WorkOrder;

import javax.annotation.Nullable;
import java.util.List;

public class BreederJob extends AbstractHerderJob<BreederConfigDataHandler.Config> {

    private final String jobId;
    // true = shearing pass (priority 1), false = breeding pass (priority 2). Only relevant when canShear = true.
    private boolean shearMode = false;

    public BreederJob(Npc npc, String jobId) {
        super(npc);
        this.jobId = jobId;
    }

    @Override public String getJobId() { return jobId; }
    @Override protected BreederConfigDataHandler.Config getConfig() { return BreederConfigDataHandler.get(jobId); }

    @Override
    protected TradeSettings tradeSettings() {
        BreederConfigDataHandler.Config cfg = getConfig();
        return cfg == null ? TradeSettings.NONE : cfg.trade;
    }

    @Override
    public List<ActivityDef> getSecondaryActivities() {
        BreederConfigDataHandler.Config cfg = getConfig();
        return cfg == null ? List.of() : cfg.secondaryActivities;
    }

    @Override
    protected void onHerdOrder(WorkOrder.Herd order, BreederConfigDataHandler.Config cfg) {
        shearMode = order.shear();
        npc.holdInMainHand(new ItemStack(shearMode ? Items.SHEARS : cfg.breedingFoodItem));
    }

    @Override
    protected boolean isAnimalReady(@Nullable Entity entity) {
        BreederConfigDataHandler.Config cfg = getConfig();
        if (cfg == null || !(entity instanceof Animal animal) || animal.getType() != cfg.entityType) return false;
        if (shearMode) return entity instanceof Shearable s && s.readyForShearing();
        return animal.getAge() == 0 && !animal.isInLove() && animal.canFallInLove();
    }

    @Override
    protected void performOnAnimal(Entity entity, BreederConfigDataHandler.Config cfg, ServerLevel level) {
        if (!(entity instanceof Animal animal) || animal.getType() != cfg.entityType) return;
        npc.swing(InteractionHand.MAIN_HAND);
        npc.notifyBlockPlaced();
        if (shearMode && entity instanceof Shearable s && s.readyForShearing()) {
            s.shear(SoundSource.PLAYERS);
        } else if (!shearMode && animal.canFallInLove()) {
            animal.setInLove(null);
        }
    }

    @Override
    protected int getActionDelay(BreederConfigDataHandler.Config cfg) {
        float min = shearMode ? cfg.shearSpeedMin : cfg.breedSpeedMin;
        float max = shearMode ? cfg.shearSpeedMax : cfg.breedSpeedMax;
        return randomDelayTicks(min, max);
    }
}
