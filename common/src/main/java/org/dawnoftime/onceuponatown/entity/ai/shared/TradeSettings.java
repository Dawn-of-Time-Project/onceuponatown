package org.dawnoftime.onceuponatown.entity.ai.shared;

import java.util.List;

// What a job declares about trading, read from its json. NONE means the NPC never opens a trade screen.
public record TradeSettings(Scope scope, List<String> productionBuildings, boolean sellsContracts, boolean whileWorking) {

    public enum Scope { NONE, BUILDING, VILLAGE }

    public static final TradeSettings NONE = new TradeSettings(Scope.NONE, List.of(), false, false);
}
