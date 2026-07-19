package com.zood.cex.perpetual.domain;

import com.zood.cex.matching.domain.Side;

public enum PositionSide {
    LONG,
    SHORT;

    public static PositionSide from(Side side, PositionAction action) {
        if (side == null || action == null) {
            throw new IllegalArgumentException("side and positionAction are required");
        }
        return switch (action) {
            case OPEN -> side == Side.BUY ? LONG : SHORT;
            case CLOSE -> side == Side.SELL ? LONG : SHORT;
        };
    }
}
