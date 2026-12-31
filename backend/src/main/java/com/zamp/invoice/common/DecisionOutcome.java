package com.zamp.invoice.common;

public enum DecisionOutcome {
    APPROVE, HOLD, REVIEW, REJECT;

    public int severity() {
        return switch (this) {
            case REJECT -> 4;
            case REVIEW -> 3;
            case HOLD -> 2;
            case APPROVE -> 1;
        };
    }
}
