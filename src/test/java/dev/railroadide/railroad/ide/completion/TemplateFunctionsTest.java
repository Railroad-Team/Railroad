package dev.railroadide.railroad.ide.completion;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

public class TemplateFunctionsTest {
    private static final Map<String, TemplateFunction> FUNCTIONS = TemplateFunctions.standard();

    @Test
    public void transformsTextCase() {
        assertEquals("HELLO", call("upper", "Hello"));
        assertEquals("hello", call("lower", "HeLLo"));
        assertEquals("Count", call("capitalize", "count"));
        assertEquals("count", call("decapitalize", "Count"));
        assertEquals("parseHttpResponse", call("camelCase", "parse_HTTPResponse"));
        assertEquals("parse_http_response", call("snakeCase", "parseHTTPResponse"));
        assertEquals("ab", call("concat", "a", "b"));
        assertEquals("", call("upper"));
    }

    @Test
    public void formatsTheCurrentDateAndRejectsInvalidPatternsQuietly() {
        LocalDate today = LocalDate.now();
        String date = call("date");
        assertTrue(date.equals(today.toString()) || date.equals(LocalDate.now().toString()), date);
        assertEquals(String.valueOf(LocalDate.now().getYear()), call("date", "yyyy"));
        assertEquals("", call("date", "HH"));
        assertEquals("", call("date", "{"));
        assertTrue(call("time").matches("\\d{2}:\\d{2}:\\d{2}"), call("time"));
    }

    @Test
    public void suppliesIdentifiersAndTheUserName() {
        assertDoesNotThrow(() -> UUID.fromString(call("uuid")));
        assertNotEquals(call("uuid"), call("uuid"));
        assertEquals(System.getProperty("user.name", ""), call("user"));
    }

    private static String call(String name, String... arguments) {
        return FUNCTIONS.get(name).apply(List.of(arguments));
    }
}
