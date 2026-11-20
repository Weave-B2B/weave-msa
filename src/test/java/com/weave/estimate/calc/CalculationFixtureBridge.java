package com.weave.estimate.calc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.estimate.dto.CalculationDtos.*;
import com.weave.estimate.service.EstimateCalculationService;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.Map;

/** Offline fixture authoring only. No HTTP route: arbitrary test rates are never accepted by production APIs. */
public final class CalculationFixtureBridge {
    public static void main(String[] args) throws Exception {
        var json = new ObjectMapper().findAndRegisterModules();
        var reader = new BufferedReader(new InputStreamReader(System.in, java.nio.charset.StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) {
            Map<String, Object> result = new LinkedHashMap<>();
            try {
                var input = json.readTree(line);
                if (input.has("schedule_request")) {
                    result.put("schedule", BusinessDayCalculator.calculate(json.treeToValue(input.get("schedule_request"), ScheduleRequest.class)));
                } else {
                    var request = json.treeToValue(input.get("request"), PricingRequest.class);
                    var calculated = PricingCalculator.calculate(request);
                    result.put("status", calculated.status()); result.put("missing", calculated.missing());
                    result.put("pricing", calculated.pricing());
                    if (calculated.pricing() != null) {
                        result.put("totals", EstimateCalculationService.laborTotals(calculated.pricing()));
                        result.put("schedule", BusinessDayCalculator.calculate(new ScheduleRequest(request.lines(),
                                new java.math.BigDecimal(calculated.pricing().hoursPerMd()),
                                json.treeToValue(input.get("calendar"), CalendarInput.class), null, null, null)));
                    }
                }
            } catch (IllegalArgumentException ex) {
                result.put("error", ex.getMessage());
            }
            System.out.println(json.writeValueAsString(result));
        }
    }
}
