package com.gl4a.utils;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * What a server can answer, remembered per server for good (#377), so an older server pays
 * at most one request asked again, once, not on every screen and app run. Plain JUnit.
 */
public class ServerCapabilitiesTest {

    @Before
    public void setUp() {
        ServerCapabilities.useMemoryStore();
    }

    @Test
    public void serverKey__byHost_portAndPath() {
        assertEquals("gitlab.com", ServerCapabilities.serverKey("https://gitlab.com"));
        assertEquals("gitlab.com", ServerCapabilities.serverKey("https://GitLab.com/"));
        assertEquals("git.example:8443/gitlab",
                ServerCapabilities.serverKey("https://git.example:8443/gitlab/"));
        assertEquals("gitlab.example.com", ServerCapabilities.serverKey("http://gitlab.example.com:80"));
    }

    @Test
    public void remembered__perServer_untilChanged() {
        assertNull(ServerCapabilities.get("https://old.example", "x"));
        ServerCapabilities.put("https://old.example/", "x", "rest");
        assertTrue(ServerCapabilities.is("https://OLD.example", "x", "rest"));
        assertFalse(ServerCapabilities.is("https://gitlab.com", "x", "rest"));
        ServerCapabilities.forget("https://old.example", "x");
        assertNull(ServerCapabilities.get("https://old.example", "x"));
        assertTrue(ServerCapabilities.getBoolean("https://old.example", "f", true));
        ServerCapabilities.putBoolean("https://old.example", "f", false);
        assertFalse(ServerCapabilities.getBoolean("https://old.example", "f", true));
    }

    @Test
    public void ciStatus__rememberedByName_notByQueryText() {
        assertEquals("without_name", CiStatus.keyOf(CiStatus.FIELDS_WITHOUT_NAME));
        assertEquals(CiStatus.FIELDS_WITHOUT_DEPRECATED,
                CiStatus.fieldsOfKey(CiStatus.keyOf(CiStatus.FIELDS_WITHOUT_DEPRECATED)));
        assertNull(CiStatus.keyOf(CiStatus.FIELDS));
        assertNull(CiStatus.fieldsOfKey(null));
        assertNull(CiStatus.fieldsOfKey("something older"));
    }

    @Test
    public void workItemFeatures__keptAsAServerCapability() {
        WorkItemFeatures.remember("https://old.example", false);
        assertFalse(ServerCapabilities.getBoolean("https://old.example/",
                WorkItemFeatures.CAPABILITY, true));
        assertFalse(WorkItemFeatures.usesFeatures("https://old.example/"));
    }

    private static java.util.Map<String, Object> error(String message, String code,
            String argument) {
        java.util.Map<String, Object> extensions = new java.util.HashMap<>();
        extensions.put("code", code);
        if (argument != null) extensions.put("argumentName", argument);
        java.util.Map<String, Object> error = new java.util.HashMap<>();
        error.put("message", message);
        error.put("extensions", extensions);
        return error;
    }

    /** Errors as GitLab 19.6.2-ee answered them on 11 Dec 2026 (#377). */
    @Test
    public void isSchemaError__onlyWhatTheSchemaHasNot() {
        assertTrue(ServerCapabilities.isSchemaError(error(
                "Field 'nope' doesn't exist on type 'Todo' (Did you mean `note`?)",
                "undefinedField", null)));
        assertTrue(ServerCapabilities.isSchemaError(error(
                "Field 'todos' doesn't accept argument 'nope'", "argumentNotAccepted", "nope")));
        assertTrue(ServerCapabilities.isSchemaError(error(
                "Argument 'type' on Field 'todos' has an invalid value ([ISSUE, NOPE])."
                        + " Expected type '[TodoTargetEnum!]'.",
                "argumentLiteralsIncompatible", "type")));
        // Messages alone, as older servers or a refusal's text give them
        assertTrue(ServerCapabilities.isSchemaError(
                "Field 'targetEntity' doesn't exist on type 'Todo'"));
        assertTrue(ServerCapabilities.isSchemaError("Field 'todos' has no argument 'type'"));
        assertTrue(ServerCapabilities.isSchemaError(
                "No such type WorkItem, so it can't be a fragment condition"));

        assertFalse(ServerCapabilities.isSchemaError(null));
        assertFalse(ServerCapabilities.isSchemaError("Request timed out."));
        assertFalse(ServerCapabilities.isSchemaError("Internal server error"));
        assertFalse(ServerCapabilities.isSchemaError(
                "Query has complexity of 301, which exceeds max complexity of 250"));
        // Another argument's value isn't the schema's
        assertFalse(ServerCapabilities.isSchemaError(error(
                "Argument 'first' on Field 'todos' has an invalid value (x).",
                "argumentLiteralsIncompatible", "first")));
    }
}
