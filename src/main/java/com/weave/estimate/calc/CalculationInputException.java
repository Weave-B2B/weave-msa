package com.weave.estimate.calc;

/** 계산 입력 오류(음수 경비, 할인 초과, 0.5 단위가 아닌 MD 등). 계산기는 값을 임의로 보정하지 않는다. */
public class CalculationInputException extends IllegalArgumentException {
    public CalculationInputException(String message) {
        super(message);
    }
}
