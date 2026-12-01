package org.dawnoftime.onceuponatown.entity.ai.shared;

// Answer channel of an NPC navigation order. Exactly one of the two callbacks is invoked per order.
public interface NavListener {
    void onArrived();
    void onBlocked();
}
