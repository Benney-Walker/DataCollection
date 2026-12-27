package com.bynexlabs.datacollection;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PersonNameTests {
    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', value = {
        "AMA||MENSAH, AMA||MENSAH, true",
        "AMA||MENSAH, Mensah||ama, true",
        "AMA|ESI|MENSAH, AMA||MENSAH, true",
        "AMA|ESI|MENSAH, AMA|YAA|MENSAH, false",
        "AMA ESI||MENSAH, AMA|ESI|MENSAH, true",
        "AMA||MENSAH-BONSU, AMA||MENSAH  BONSU, true",
        "JOHN||O'BRIEN, JOHN||OBRIEN, true",
        "RENÉ||ADDO, RENE||ADDO, true",
        "AMA||MENSAH, AMA||OWUSU, false",
        "AMA||AMA, AMA||MENSAH, false",
        "-||-, .||., false",
    })
    void matches(String a, String b, boolean expected) {
        assertEquals(expected, name(a).matches(name(b)));
        assertEquals(expected, name(b).matches(name(a)));
    }

    private static PersonName name(String s) {
        String[] p = s.split("\\|", -1);
        return PersonName.of(Map.of("firstName", p[0], "middleName", p[1], "lastName", p[2]));
    }
}
