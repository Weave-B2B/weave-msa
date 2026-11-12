package com.weave.run.entity;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.List;

/** AI Server의 Stage와 같은 값(agent1~3). 선행 관계는 고정 단계 구조다. */
public enum AgentType {
    AGENT1("agent1"), AGENT2("agent2"), AGENT3("agent3");

    private final String wire;

    AgentType(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static AgentType fromWire(String value) {
        for (AgentType type : values()) {
            if (type.wire.equals(value)) return type;
        }
        throw new IllegalArgumentException("지원하지 않는 agent_type: " + value);
    }

    /** 이 Agent가 입력으로 쓰는 선행 Agent들 (AI Server AGENT_PREREQUISITES와 같은 순서) */
    public List<AgentType> prerequisites() {
        return switch (this) {
            case AGENT1 -> List.of();
            case AGENT2 -> List.of(AGENT1);
            case AGENT3 -> List.of(AGENT1, AGENT2);
        };
    }
}
