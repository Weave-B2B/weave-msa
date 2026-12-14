package com.weave.estimate.calc;
import static org.assertj.core.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.estimate.dto.CalculationDtos.*;
import org.junit.jupiter.api.Test;
class QuoteCommercialTermsTest {
 private static final ObjectMapper JSON=new ObjectMapper();

 @Test void extendedRolesUseRegisteredRatesAndRemainInRoleTotals() throws Exception {
  for (String role : java.util.List.of("AI", "INFRA", "SEC", "DEVOPS", "DBA", "SRE")) {
   var input = JSON.readValue("""
     {"rate_card":{"id":"test","hours_per_md":8,"rates":{"%s":{"cost":240000,"price":360000}}},
      "policy":{"status":"CONFIRMED"},"lines":[{"role":"%s","md":1.25}],
      "adjustments":{"expenses_state":"CONFIRMED_NONE"}}
     """.formatted(role, role), PricingRequest.class);
   var pricing = PricingCalculator.calculate(input).pricing();
   assertThat(pricing.totalHours()).isEqualTo("10");
   assertThat(pricing.laborCost()).isEqualTo(300000);
   assertThat(pricing.supplyAmount()).isEqualTo(450000);
   assertThat(pricing.mdByRole()).containsEntry(role, "1.25");
  }
 }
 private PricingRequest request(String lines,String adjustments)throws Exception {
  return JSON.readValue("{\"rate_card\":{\"id\":\"test\",\"hours_per_md\":8,\"rates\":{\"BE\":{\"cost\":400000,\"price\":600000}}},\"policy\":{\"status\":\"CONFIRMED\"},\"lines\":"+lines+",\"adjustments\":"+adjustments+"}",PricingRequest.class);
 }
 @Test void quarterMdSupportsTwoHours()throws Exception{var p=PricingCalculator.calculate(request("[{\"role\":\"BE\",\"md\":0.25}]","{\"expenses_state\":\"CONFIRMED_NONE\"}")).pricing();assertThat(p.totalHours()).isEqualTo("2");assertThat(p.supplyAmount()).isEqualTo(150000);assertThat(p.laborCost()).isEqualTo(100000);}
 @Test void nonbillableKeepsEffortAndCost()throws Exception{var p=PricingCalculator.calculate(request("[{\"role\":\"BE\",\"md\":0.25,\"billable\":false}]","{\"expenses_state\":\"CONFIRMED_NONE\"}")).pricing();assertThat(p.totalHours()).isEqualTo("2");assertThat(p.laborCost()).isEqualTo(100000);assertThat(p.supplyAmount()).isZero();assertThat(p.profit()).isEqualTo(-100000);assertThat(p.profitRatio()).isNull();}
 @Test void discountThenSurchargeThenVat()throws Exception{var p=PricingCalculator.calculate(request("[{\"role\":\"BE\",\"md\":1}]","{\"expenses_state\":\"CONFIRMED_NONE\",\"discount\":{\"ratio\":0.1},\"surcharge_ratio\":0.2}")).pricing();assertThat(p.discountAmount()).isEqualTo(60000);assertThat(p.surchargeAmount()).isEqualTo(108000);assertThat(p.supplyAmount()).isEqualTo(648000);assertThat(p.vatAmount()).isEqualTo(64800);assertThat(p.totalWithVat()).isEqualTo(712800);}
 @Test void includedVatIsNotAddedAgain()throws Exception{var p=PricingCalculator.calculate(request("[{\"role\":\"BE\",\"md\":1}]","{\"expenses_state\":\"CONFIRMED_NONE\",\"vat_mode\":\"INCLUSIVE\"}")).pricing();assertThat(p.vatIncluded()).isTrue();assertThat(p.totalWithVat()).isEqualTo(600000);assertThat(p.supplyAmount()).isEqualTo(545455);assertThat(p.vatAmount()).isEqualTo(54545);assertThat(p.profit()).isEqualTo(145455);}
 @Test void exemptHasNoVat()throws Exception{var p=PricingCalculator.calculate(request("[{\"role\":\"BE\",\"md\":1}]","{\"expenses_state\":\"CONFIRMED_NONE\",\"vat_mode\":\"EXEMPT\"}")).pricing();assertThat(p.supplyAmount()).isEqualTo(600000);assertThat(p.vatAmount()).isZero();}
 @Test void invalidSurchargeAndVatAreRejected()throws Exception{var a=request("[{\"role\":\"BE\",\"md\":1}]","{\"surcharge_ratio\":1.01}");assertThatThrownBy(()->PricingCalculator.calculate(a)).isInstanceOf(CalculationInputException.class);var b=request("[{\"role\":\"BE\",\"md\":1}]","{\"vat_mode\":\"ANY\"}");assertThatThrownBy(()->PricingCalculator.calculate(b)).isInstanceOf(CalculationInputException.class);}
}
