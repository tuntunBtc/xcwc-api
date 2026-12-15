package com.yanji;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BrandCityCodesTest {

    @Test
    void allCityCodesAreUniqueAndMatchProvinceCityFormat() {
        Set<String> seen = new HashSet<>();
        for (String cityName : BrandCityCodes.names()) {
            String code = BrandCityCodes.code(cityName);
            assertThat(code).as("city code for %s", cityName)
                .isNotBlank()
                .matches("(?:[A-Z]{2}-)?[A-Z]{2,3}");
            assertThat(seen.add(code)).as("duplicate city code %s for %s", code, cityName).isTrue();
            assertThat(BrandCityCodes.code(cityName + "市")).isEqualTo(code);
        }
        assertThat(BrandCityCodes.code("杭州")).isEqualTo("ZJ-HZ");
        assertThat(BrandCityCodes.code("湖州")).isEqualTo("ZJ-HUZ");
        assertThat(BrandCityCodes.code("苏州")).isEqualTo("JS-SZ");
        assertThat(BrandCityCodes.code("深圳")).isEqualTo("GD-SZ");
        assertThat(BrandCityCodes.code("黄山")).isEqualTo("AH-HS");
        assertThat(BrandCityCodes.code("扬州")).isEqualTo("JS-YZ");
        assertThat(BrandCityCodes.code("北京")).isEqualTo("BJ");
        assertThat(BrandCityCodes.code("上海")).isEqualTo("SH");
    }

    @Test
    void birdCodesSupportBothLegacyAndProvincePrefixedFormats() {
        assertThat(BirdCodes.validate("HZ-HY-202612010001")).isEqualTo("HZ-HY-202612010001");
        assertThat(BirdCodes.validate("HZ-GUIHUA-202612090001")).isEqualTo("HZ-GUIHUA-202612090001");
        assertThat(BirdCodes.validate("ZJ-HZ-GUIHUA-202612120001")).isEqualTo("ZJ-HZ-GUIHUA-202612120001");
        assertThat(BirdCodes.validate("ZJ-HUZ-GUIHUA-202612120001")).isEqualTo("ZJ-HUZ-GUIHUA-202612120001");
        assertThat(BirdCodes.validate("BJ-HY-12345")).isEqualTo("BJ-HY-12345");
        assertThat(BirdCodes.validate("AH-HS-YINGKE-1")).isEqualTo("AH-HS-YINGKE-1");

        assertThatThrownBy(() -> BirdCodes.validate("HANGZHOU-GUIHUA-1"))
            .isInstanceOf(RegistrationService.Failure.class);
        assertThatThrownBy(() -> BirdCodes.validate("ZJ-HZ-GUIHUA-0123"))
            .isInstanceOf(RegistrationService.Failure.class);
        assertThatThrownBy(() -> BirdCodes.validate("ZJ-HZ-TOOLONGIP99-1"))
            .isInstanceOf(RegistrationService.Failure.class);
        assertThatThrownBy(() -> BirdCodes.validate("ZJ-HZ-GUIHUA-1234567890123456789012"))
            .isInstanceOf(RegistrationService.Failure.class);
    }
}
