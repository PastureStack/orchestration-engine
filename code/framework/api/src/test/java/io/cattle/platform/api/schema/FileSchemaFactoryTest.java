package io.cattle.platform.api.schema;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import io.github.ibuildthecloud.gdapi.factory.SchemaFactory;
import io.github.ibuildthecloud.gdapi.factory.impl.AbstractSchemaFactory;
import io.github.ibuildthecloud.gdapi.model.Schema;
import io.github.ibuildthecloud.gdapi.model.Field;
import io.github.ibuildthecloud.gdapi.model.impl.FieldImpl;
import io.github.ibuildthecloud.gdapi.model.impl.SchemaImpl;
import io.github.ibuildthecloud.gdapi.url.UrlBuilder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectOutputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class FileSchemaFactoryTest {

    private ClassLoader originalClassLoader;

    @Before
    public void captureClassLoader() {
        originalClassLoader = Thread.currentThread().getContextClassLoader();
    }

    @After
    public void restoreClassLoader() {
        Thread.currentThread().setContextClassLoader(originalClassLoader);
    }

    @Test
    public void readsSerializedSchemaList() throws Exception {
        String resourceName = "schemas/test-schema.bin";
        SchemaImpl schema = schema("machine", "machines");
        Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName,
                serialize(Arrays.<Object>asList(schema))));

        FileSchemaFactory factory = factory(resourceName);

        factory.start();

        assertEquals(1, factory.listSchemas().size());
        Schema loaded = factory.listSchemas().get(0);
        assertEquals("machine", loaded.getId());
        assertSame(loaded, factory.getSchema("machine"));
        assertSame(loaded, factory.getSchema("machines"));
        assertEquals("schema", loaded.getType());
    }

    @Test(expected = ClassCastException.class)
    public void rejectsSerializedListWithNonSchemaElement() throws Exception {
        String resourceName = "schemas/invalid-schema.bin";
        Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName,
                serialize(Arrays.<Object>asList("not-a-schema"))));

        factory(resourceName).start();
    }

    @Test
    public void enrichesFrozenV1ProjectMemberIdentityTypesFromCoreSchema() throws Exception {
        String resourceName = "schemas/v1-project-member.bin";
        SchemaImpl frozen = schema("projectMember", "projectMembers");
        FieldImpl frozenField = new FieldImpl();
        frozenField.setOptions(new ArrayList<String>(Arrays.asList(
                "rancher_id", "openldap_user", "openldap_group")));
        frozen.getResourceFields().put("externalIdType", frozenField);

        SchemaImpl core = schema("projectMember", "projectMembers");
        FieldImpl coreField = new FieldImpl();
        coreField.setOptions(new ArrayList<String>(Arrays.asList(
                "rancher_id", "oidc_user", "oidc_group")));
        core.getResourceFields().put("externalIdType", coreField);

        Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName,
                serialize(Arrays.<Object>asList(frozen))));
        FileSchemaFactory factory = factory(resourceName, new SingleSchemaFactory(core));

        factory.start();

        assertEquals(Arrays.asList("rancher_id", "openldap_user", "openldap_group",
                "oidc_user", "oidc_group"), factory.getSchema("projectMember")
                .getResourceFields().get("externalIdType").getOptions());
    }

    @Test
    public void exposesFrozenV1ProjectTemplatePublicStateWithoutGrantingWrites() throws Exception {
        String resourceName = "schemas/v1-project-template-user.bin";
        SchemaImpl frozen = schema("projectTemplate", "projectTemplates");
        SchemaImpl core = schema("projectTemplate", "projectTemplates");
        FieldImpl coreField = new FieldImpl();
        coreField.setName("isPublic");
        coreField.setType("boolean");
        coreField.setCreate(true);
        coreField.setUpdate(true);
        core.getResourceFields().put("isPublic", coreField);

        Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName,
                serialize(Arrays.<Object>asList(frozen))));
        FileSchemaFactory factory = factory(resourceName, new SingleSchemaFactory(core));
        factory.start();

        FieldImpl loaded = (FieldImpl) factory.getSchema("projectTemplate")
                .getResourceFields().get("isPublic");
        assertNotNull(loaded);
        assertNotSame(coreField, loaded);
        assertEquals("boolean", loaded.getType());
        assertTrue(loaded.isIncludeInList());
        assertFalse(loaded.isCreate());
        assertFalse(loaded.isUpdate());
        assertFalse(loaded.isReadOnCreateOnly());
        assertTrue("The current core schema must not be modified", coreField.isCreate());
        assertTrue(coreField.isUpdate());
    }

    @Test
    public void preservesExistingFrozenV1AdminProjectTemplatePermissions() throws Exception {
        String resourceName = "schemas/v1-project-template-admin.bin";
        SchemaImpl frozen = schema("projectTemplate", "projectTemplates");
        FieldImpl frozenField = new FieldImpl();
        frozenField.setCreate(true);
        frozenField.setUpdate(true);
        frozen.getResourceFields().put("isPublic", frozenField);
        SchemaImpl core = schema("projectTemplate", "projectTemplates");
        core.getResourceFields().put("isPublic", new FieldImpl());

        Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName,
                serialize(Arrays.<Object>asList(frozen))));
        FileSchemaFactory factory = factory(resourceName, new SingleSchemaFactory(core));
        factory.start();

        FieldImpl loaded = (FieldImpl) factory.getSchema("projectTemplate")
                .getResourceFields().get("isPublic");
        assertTrue(loaded.isCreate());
        assertTrue(loaded.isUpdate());
    }

    @Test
    public void repairsThePackagedFrozenV1UserSchemaNotOnlySyntheticFixtures() throws Exception {
        String resourceName = "schema/v1/user.ser";
        Path current = Paths.get("").toAbsolutePath();
        while (current != null && !Files.isRegularFile(
                current.resolve("resources/content/").resolve(resourceName))) {
            current = current.getParent();
        }
        assertNotNull("Unable to locate the packaged frozen v1 schema", current);

        SchemaImpl core = schema("projectTemplate", "projectTemplates");
        FieldImpl coreField = new FieldImpl();
        coreField.setName("isPublic");
        coreField.setType("boolean");
        coreField.setCreate(true);
        coreField.setUpdate(true);
        core.getResourceFields().put("isPublic", coreField);

        Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName,
                Files.readAllBytes(current.resolve("resources/content/").resolve(resourceName))));
        FileSchemaFactory factory = factory(resourceName, new SingleSchemaFactory(core));
        factory.start();

        FieldImpl loaded = (FieldImpl) factory.getSchema("projectTemplate")
                .getResourceFields().get("isPublic");
        assertNotNull(loaded);
        assertFalse(loaded.isCreate());
        assertFalse(loaded.isUpdate());
        assertEquals("boolean", loaded.getType());
    }

    @Test
    public void doesNotWidenOptionsOnUnrelatedFrozenSchemas() throws Exception {
        String resourceName = "schemas/v1-account.bin";
        SchemaImpl frozen = schema("account", "accounts");
        FieldImpl frozenField = new FieldImpl();
        frozenField.setOptions(new ArrayList<String>(Arrays.asList("legacy")));
        frozen.getResourceFields().put("kind", frozenField);

        SchemaImpl core = schema("account", "accounts");
        FieldImpl coreField = new FieldImpl();
        coreField.setOptions(new ArrayList<String>(Arrays.asList("legacy", "new")));
        core.getResourceFields().put("kind", coreField);

        Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName,
                serialize(Arrays.<Object>asList(frozen))));
        FileSchemaFactory factory = factory(resourceName, new SingleSchemaFactory(core));

        factory.start();

        assertEquals(Arrays.asList("legacy"), factory.getSchema("account")
                .getResourceFields().get("kind").getOptions());
    }

    private FileSchemaFactory factory(String resourceName) {
        return factory(resourceName, new EmptySchemaFactory());
    }

    @Test
    public void restoresOnlyNativeReadFieldInPackagedFrozenVolumeRoleSchemas() throws Exception {
        SchemaImpl core = schema("volume", "volumes");
        FieldImpl coreField = new FieldImpl();
        coreField.setName("isNative");
        coreField.setType("boolean");
        coreField.setDefault(Boolean.FALSE);
        // Even a more permissive parent cannot grant writes through this merge.
        coreField.setCreate(true);
        coreField.setUpdate(true);
        core.getResourceFields().put("isNative", coreField);
        Path root = Paths.get("").toAbsolutePath();
        while (root != null && !Files.isRegularFile(root.resolve("resources/content/schema/v1/owner.ser"))) {
            root = root.getParent();
        }
        assertNotNull("Packaged frozen role schemas are required", root);
        for (String role : Arrays.asList("owner", "member", "readonly", "restricted", "user", "admin")) {
            String resourceName = "schema/v1/" + role + ".ser";
            byte[] bytes = Files.readAllBytes(root.resolve("resources/content/").resolve(resourceName));
            Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName, bytes));
            FileSchemaFactory original = factory(resourceName);
            original.start();
            Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName, bytes));
            FileSchemaFactory repaired = factory(resourceName, new SingleSchemaFactory(core));
            repaired.start();

            Schema before = original.getSchema("volume"), after = repaired.getSchema("volume");
            assertNotNull(role, before);
            assertNotNull(role, after);
            Map<String, FieldImpl> originalFields = new LinkedHashMap<String, FieldImpl>();
            for (Map.Entry<String, io.github.ibuildthecloud.gdapi.model.Field> entry : before.getResourceFields().entrySet()) {
                originalFields.put(entry.getKey(), (FieldImpl) entry.getValue());
            }
            FieldImpl actual = (FieldImpl) after.getResourceFields().get("isNative");
            assertNotNull(role, actual);
            assertEquals(role, "boolean", actual.getType());
            assertEquals(role, Boolean.FALSE, actual.getDefault());
            assertFalse(role, actual.isNullable());
            assertFalse(role, actual.isCreate());
            assertFalse(role, actual.isUpdate());
            assertFalse(role, actual.isReadOnCreateOnly());
            assertTrue(role, actual.isIncludeInList());
            assertEquals(role, before.getCollectionMethods(), after.getCollectionMethods());
            assertEquals(role, before.getResourceMethods(), after.getResourceMethods());
            assertTrue(role + "/resourceActions", Arrays.equals(
                    serialize(Arrays.<Object>asList(before.getResourceActions())),
                    serialize(Arrays.<Object>asList(after.getResourceActions()))));
            assertTrue(role + "/collectionActions", Arrays.equals(
                    serialize(Arrays.<Object>asList(before.getCollectionActions())),
                    serialize(Arrays.<Object>asList(after.getCollectionActions()))));
            for (Map.Entry<String, FieldImpl> entry : originalFields.entrySet()) {
                if (!"isNative".equals(entry.getKey())) {
                    assertTrue(role, after.getResourceFields().containsKey(entry.getKey()));
                    assertTrue(role + "/" + entry.getKey(), Arrays.equals(
                            serialize(Arrays.<Object>asList(entry.getValue())),
                            serialize(Arrays.<Object>asList(after.getResourceFields().get(entry.getKey())))));
                }
            }
            assertEquals(role, originalFields.size() + (originalFields.containsKey("isNative") ? 0 : 1),
                    after.getResourceFields().size());
        }
        assertTrue("Parent permissions must remain unchanged", coreField.isCreate());
        assertTrue(coreField.isUpdate());
    }

    private FileSchemaFactory factory(String resourceName, SchemaFactory schemaFactory) {
        FileSchemaFactory factory = new FileSchemaFactory();
        factory.setFile(resourceName);
        factory.setSchemaFactory(schemaFactory);
        return factory;
    }

    @Test
    public void preservesCreateOnlyApiKeyFlagInThePackagedFrozenV1UserSchema() throws Exception {
        String resourceName = "schema/v1/user.ser";
        Path root = Paths.get("").toAbsolutePath();
        while (root != null && !Files.isRegularFile(root.resolve("resources/content/").resolve(resourceName))) {
            root = root.getParent();
        }
        assertNotNull("Packaged frozen v1 schema is required", root);
        Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName,
                Files.readAllBytes(root.resolve("resources/content/").resolve(resourceName))));
        FileSchemaFactory factory = factory(resourceName);
        factory.start();

        Schema keySchema = factory.getSchema("apiKey");
        assertNotNull(keySchema);
        FieldImpl field = (FieldImpl) keySchema.getResourceFields().get("secretValue");
        assertNotNull(field);
        assertTrue("Frozen v1 must retain the o overlay, not only the dynamic schema", field.isReadOnCreateOnly());
        assertTrue(field.isIncludeInList());
    }

    private SchemaImpl schema(String id, String pluralName) {
        SchemaImpl schema = new SchemaImpl();
        schema.setId(id);
        schema.setPluralName(pluralName);
        schema.setList(false);
        Map<String, URL> links = new LinkedHashMap<String, URL>();
        links.put(UrlBuilder.SELF, null);
        schema.setLinks(links);
        return schema;
    }

    @Test
    public void v1KeyPolicyContractMatchesCoreWhileFrozenFieldsAndPermissionsStayIntact() throws Exception {
        for (boolean writable : List.of(true, false)) {
            SchemaImpl frozen = schema("apiKey", "apiKeys");
            frozen.setCollectionMethods(writable ? new ArrayList<>(List.of("GET", "POST")) : new ArrayList<>(List.of("GET")));
            frozen.setResourceMethods(writable ? new ArrayList<>(List.of("GET", "PUT", "DELETE")) : new ArrayList<>(List.of("GET")));
            FieldImpl frozenSecret = new FieldImpl();
            frozenSecret.setType("password"); frozenSecret.setReadOnCreateOnly(true);
            frozen.getResourceFields().put("secretValue", frozenSecret);
            FieldImpl frozenName = new FieldImpl(); frozenName.setCreate(writable); frozenName.setUpdate(writable);
            frozen.getResourceFields().put("name", frozenName);
            byte[] originalSecret = serialize(List.of(frozenSecret));
            byte[] originalName = serialize(List.of(frozenName));
            SchemaImpl core = schema("apiKey", "apiKeys");
            FieldImpl policy = new FieldImpl(); policy.setType("map[json]"); policy.setCreate(true); policy.setUpdate(true);
            core.getResourceFields().put("apiKeyPolicy", policy);
            FieldImpl revision = new FieldImpl(); revision.setType("int"); revision.setUpdate(true);
            core.getResourceFields().put("apiKeyPolicyRevision", revision);
            FieldImpl ticket = new FieldImpl(); ticket.setType("password"); ticket.setCreate(true); ticket.setUpdate(true); ticket.setIncludeInList(false);
            core.getResourceFields().put("securityConfirmation", ticket);
            SchemaImpl restrictedCore = schema("apiKeyRestricted", "apiKeyRestricteds");
            restrictedCore.getResourceFields().putAll(core.getResourceFields());
            SchemaImpl previewCore = schema("apiKeyPolicyPreview", "apiKeyPolicyPreviews");
            previewCore.setCollectionMethods(new ArrayList<>(List.of("POST")));
            previewCore.getResourceFields().put("apiKeyPolicy", new FieldImpl(policy));
            Map<String, Schema> cores = Map.of(core.getId(), core, restrictedCore.getId(), restrictedCore,
                    previewCore.getId(), previewCore);
            SchemaFactory parent = new EmptySchemaFactory() {
                @Override public Schema getSchema(String type) { return cores.get(type); }
            };
            String resourceName = "schemas/api-key-policy-v1-" + writable + ".bin";
            Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName, serialize(List.of(frozen))));
            FileSchemaFactory factory = factory(resourceName, parent); factory.start();
            Schema loaded = factory.getSchema("apiKey");
            assertTrue(Arrays.equals(originalSecret, serialize(List.of(loaded.getResourceFields().get("secretValue")))));
            assertTrue(Arrays.equals(originalName, serialize(List.of(loaded.getResourceFields().get("name")))));
            assertEquals(frozen.getResourceMethods(), loaded.getResourceMethods());
            assertEquals(frozen.getCollectionMethods(), loaded.getCollectionMethods());
            for (String name : List.of("apiKeyPolicy", "apiKeyPolicyRevision", "securityConfirmation")) {
                Field field = loaded.getResourceFields().get(name);
                assertEquals(core.getResourceFields().get(name).getType(), field.getType());
                assertEquals(writable && core.getResourceFields().get(name).isCreate(), field.isCreate());
                assertEquals(writable && core.getResourceFields().get(name).isUpdate(), field.isUpdate());
                assertNotSame(core.getResourceFields().get(name), field);
            }
            Schema restricted = factory.getSchema("apiKeyRestricted");
            assertNotNull(restricted);
            assertEquals(loaded.getResourceMethods(), restricted.getResourceMethods());
            assertEquals(loaded.getResourceFields().keySet(), restricted.getResourceFields().keySet());
            assertEquals(writable, factory.getSchema("apiKeyPolicyPreview") != null);
            assertTrue(policy.isCreate()); assertTrue(policy.isUpdate());
        }
    }

    private byte[] serialize(List<Object> schemas) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ObjectOutputStream oos = new ObjectOutputStream(baos);
        oos.writeObject(schemas);
        oos.close();
        return baos.toByteArray();
    }

    @Test
    public void supplementsPackagedV1AuditMetadataWithoutGrantingSchemaAccessOrWrites() throws Exception {
        List<String> names = List.of("eventId", "keyId", "decision", "outcome", "httpStatus", "requestId",
                "actor", "targetType", "targetId", "operation", "policyRevision", "reason", "phase",
                "preview", "processId", "processName", "hostUuid", "failureCode");
        SchemaImpl core = schema("auditLog", "auditLogs");
        for (String name : names) {
            FieldImpl field = new FieldImpl();
            field.setType("preview".equals(name) ? "boolean" : "httpStatus".equals(name) ? "int" : "string");
            field.setCreate(true); field.setUpdate(true); field.setReadOnCreateOnly(true);
            core.getResourceFields().put(name, field);
        }
        // A new arbitrary parent field must not leak into the frozen contract.
        core.getResourceFields().put("sensitivePayload", new FieldImpl());
        Path root = Paths.get("").toAbsolutePath();
        while (root != null && !Files.isRegularFile(root.resolve("resources/content/schema/v1/admin.ser"))) {
            root = root.getParent();
        }
        assertNotNull("Packaged role schemas are required", root);
        int auditedRoles = 0;
        for (String role : List.of("admin", "user", "owner", "member", "restricted", "readonly")) {
            String resourceName = "schema/v1/" + role + ".ser";
            byte[] bytes = Files.readAllBytes(root.resolve("resources/content/").resolve(resourceName));
            Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName, bytes));
            FileSchemaFactory original = factory(resourceName); original.start();
            Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName, bytes));
            FileSchemaFactory repaired = factory(resourceName, new SingleSchemaFactory(core)); repaired.start();
            Schema before = original.getSchema("auditLog"), after = repaired.getSchema("auditLog");
            assertEquals(role, original.listSchemas().size(), repaired.listSchemas().size());
            if (before == null) {
                assertTrue(role + " must not acquire audit access", after == null);
                continue;
            }
            auditedRoles++;
            assertNotNull(role, after);
            assertEquals(role, before.getCollectionMethods(), after.getCollectionMethods());
            assertEquals(role, before.getResourceMethods(), after.getResourceMethods());
            assertTrue(Arrays.equals(serialize(List.of(before.getResourceActions())), serialize(List.of(after.getResourceActions()))));
            assertTrue(Arrays.equals(serialize(List.of(before.getCollectionActions())), serialize(List.of(after.getCollectionActions()))));
            for (Map.Entry<String, Field> entry : before.getResourceFields().entrySet()) {
                assertTrue(role + "/" + entry.getKey(), Arrays.equals(serialize(List.of(entry.getValue())),
                        serialize(List.of(after.getResourceFields().get(entry.getKey())))));
            }
            for (String name : names) {
                Field field = after.getResourceFields().get(name);
                assertNotNull(role + "/" + name, field);
                if (before.getResourceFields().containsKey(name)) continue;
                assertNotSame(core.getResourceFields().get(name), field);
                assertEquals(core.getResourceFields().get(name).getType(), field.getType());
                assertFalse(field.isCreate()); assertFalse(field.isUpdate());
                assertFalse(field.isReadOnCreateOnly()); assertTrue(field.isIncludeInList());
            }
            assertFalse(after.getResourceFields().containsKey("sensitivePayload"));
        }
        assertTrue("The real frozen audit schemas must be exercised", auditedRoles > 0);
        assertTrue(core.getResourceFields().get("keyId").isCreate());
        assertTrue(core.getResourceFields().get("keyId").isUpdate());
    }

    @Test
    public void supplementsApiKeyMfaPurposeInPackagedFrozenV1RolesWithoutChangingOtherContracts() throws Exception {
        SchemaImpl core = mfaSchema("mfaOperation", List.of("oidcAccessPolicyUpdate", "apiKeyPolicyUpdate", "futurePurpose"));
        byte[] coreBefore = serialize(List.of(core));
        Path root = Paths.get("").toAbsolutePath();
        while (root != null && !Files.isRegularFile(root.resolve("resources/content/schema/v1/admin.ser"))) {
            root = root.getParent();
        }
        assertNotNull("Packaged role schemas are required", root);
        int supplementedRoles = 0, unchangedRoles = 0;
        for (String role : List.of("admin", "user", "owner", "member", "restricted", "readonly")) {
            String resourceName = "schema/v1/" + role + ".ser";
            Path frozenFile = root.resolve("resources/content/").resolve(resourceName);
            byte[] bytes = Files.readAllBytes(frozenFile);
            FileSchemaFactory original = loadSchemas(resourceName, bytes, new EmptySchemaFactory());
            FileSchemaFactory repaired = loadSchemas(resourceName, bytes, new SingleSchemaFactory(core));
            assertEquals(role, original.listSchemas().size(), repaired.listSchemas().size());
            Schema before = original.getSchema("mfaOperation"), after = repaired.getSchema("mfaOperation");
            if (before == null) {
                assertTrue(role + " must not acquire MFA schema access", after == null);
                unchangedRoles++;
            } else {
                Field purpose = before.getResourceFields().get("purpose");
                boolean authorized = before.getCollectionMethods().contains("POST") && purpose != null && purpose.isCreate();
                if (authorized) {
                    assertFalse(role + " must exercise the old frozen purpose", purpose.getOptions().contains("apiKeyPolicyUpdate"));
                    List<String> expected = new ArrayList<>(purpose.getOptions());
                    expected.add("apiKeyPolicyUpdate");
                    assertEquals(role, expected, after.getResourceFields().get("purpose").getOptions());
                    assertEquals(role, 1, Collections.frequency(after.getResourceFields().get("purpose").getOptions(), "apiKeyPolicyUpdate"));
                    assertOnlyPurposeOptionsChanged(role, before, after);
                    supplementedRoles++;
                } else {
                    assertSerializedSchemaEquals(role, before, after);
                    unchangedRoles++;
                }
            }
            assertTrue(role + " frozen file must remain unchanged", Arrays.equals(bytes, Files.readAllBytes(frozenFile)));
        }
        assertTrue("Real frozen roles must exercise the new purpose", supplementedRoles > 0);
        assertTrue("Real frozen roles without MFA access must remain unchanged", unchangedRoles > 0);
        assertTrue("The core schema must remain unchanged", Arrays.equals(coreBefore, serialize(List.of(core))));
    }

    @Test
    public void doesNotGrantMfaPurposeForMissingOrUnauthorizedFrozenContracts() throws Exception {
        for (String scenario : List.of("noSchema", "noPurpose", "noCore", "noCorePurpose", "noCoreOptions",
                "unsupportedCorePurpose", "noPost", "noCreate", "unrelatedSchema")) {
            SchemaImpl frozen = mfaSchema("unrelatedSchema".equals(scenario) ? "otherOperation" : "mfaOperation",
                    List.of("oidcAccessPolicyUpdate"));
            SchemaImpl core = mfaSchema(frozen.getId(), List.of("oidcAccessPolicyUpdate", "apiKeyPolicyUpdate"));
            if ("noPurpose".equals(scenario)) frozen.getResourceFields().remove("purpose");
            if ("noCorePurpose".equals(scenario)) core.getResourceFields().remove("purpose");
            if ("noCoreOptions".equals(scenario)) ((FieldImpl) core.getResourceFields().get("purpose")).setOptions(null);
            if ("unsupportedCorePurpose".equals(scenario)) {
                ((FieldImpl) core.getResourceFields().get("purpose")).setOptions(List.of("oidcAccessPolicyUpdate", "apiKeyPolicyUpdateOther"));
            }
            if ("noPost".equals(scenario)) frozen.setCollectionMethods(new ArrayList<>(List.of("GET")));
            if ("noCreate".equals(scenario)) ((FieldImpl) frozen.getResourceFields().get("purpose")).setCreate(false);
            byte[] bytes = serialize("noSchema".equals(scenario) ? Collections.emptyList() : List.of(frozen));
            String resourceName = "schemas/mfa-purpose-" + scenario + ".bin";
            FileSchemaFactory original = loadSchemas(resourceName, bytes, new EmptySchemaFactory());
            FileSchemaFactory repaired = loadSchemas(resourceName, bytes,
                    "noCore".equals(scenario) ? new EmptySchemaFactory() : new SingleSchemaFactory(core));
            assertEquals(scenario, original.listSchemas().size(), repaired.listSchemas().size());
            if ("noSchema".equals(scenario)) {
                assertTrue(scenario, repaired.getSchema("mfaOperation") == null);
            } else {
                assertSerializedSchemaEquals(scenario, original.getSchema(frozen.getId()), repaired.getSchema(frozen.getId()));
            }
        }
    }

    @Test
    public void addsOnlyExactApiKeyMfaPurposeOnceAndPreservesExistingOptions() throws Exception {
        for (boolean alreadyPresent : List.of(false, true)) {
            List<String> options = new ArrayList<>(List.of("oidcAccessPolicyUpdate", "legacyPurpose", "legacyPurpose"));
            if (alreadyPresent) options.add("apiKeyPolicyUpdate");
            SchemaImpl frozen = mfaSchema("mfaOperation", options);
            SchemaImpl core = mfaSchema("mfaOperation", List.of("apiKeyPolicyUpdate", "apiKeyPolicyUpdate", "futurePurpose"));
            byte[] coreBefore = serialize(List.of(core));
            String resourceName = "schemas/mfa-purpose-once-" + alreadyPresent + ".bin";
            byte[] bytes = serialize(List.of(frozen));
            FileSchemaFactory original = loadSchemas(resourceName, bytes, new EmptySchemaFactory());
            FileSchemaFactory repaired = loadSchemas(resourceName, bytes, new SingleSchemaFactory(core));
            repaired.start();
            Schema after = repaired.getSchema("mfaOperation");
            if (!alreadyPresent) options.add("apiKeyPolicyUpdate");
            assertEquals(options, after.getResourceFields().get("purpose").getOptions());
            assertEquals(1, Collections.frequency(after.getResourceFields().get("purpose").getOptions(), "apiKeyPolicyUpdate"));
            assertOnlyPurposeOptionsChanged("existing=" + alreadyPresent, original.getSchema("mfaOperation"), after);
            assertTrue("The core schema must remain unchanged", Arrays.equals(coreBefore, serialize(List.of(core))));
        }
    }

    private SchemaImpl mfaSchema(String id, List<String> purposes) {
        SchemaImpl schema = schema(id, id + "s");
        schema.setCollectionMethods(new ArrayList<>(List.of("POST")));
        schema.setResourceMethods(new ArrayList<>());
        FieldImpl purpose = new FieldImpl();
        purpose.setType("enum"); purpose.setCreate(true); purpose.setUpdate(false); purpose.setNullable(true);
        purpose.setOptions(new ArrayList<>(purposes));
        schema.getResourceFields().put("purpose", purpose);
        FieldImpl operation = new FieldImpl();
        operation.setType("enum"); operation.setCreate(true); operation.setOptions(List.of("beginSecurityConfirmation"));
        schema.getResourceFields().put("operation", operation);
        FieldImpl confirmation = new FieldImpl();
        confirmation.setType("password"); confirmation.setCreate(true); confirmation.setReadOnCreateOnly(true);
        confirmation.setIncludeInList(false); confirmation.setNullable(true);
        schema.getResourceFields().put("securityConfirmation", confirmation);
        return schema;
    }

    @Test
    public void exposesPersistedLbSecondaryConfigurationsInFrozenViews() throws Exception {
        SchemaImpl frozen = schema("loadBalancerService", "loadbalancerservices");
        frozen.setCollectionMethods(new ArrayList<>(List.of("GET", "POST")));
        frozen.setResourceMethods(new ArrayList<>(List.of("GET", "PUT")));
        SchemaImpl core = schema("loadBalancerService", "loadbalancerservices");
        FieldImpl secondary = new FieldImpl(); secondary.setType("array[secondaryLaunchConfig]");
        secondary.setCreate(true); secondary.setUpdate(true);
        secondary.getAttributes().put("extendFrozenSchema", true);
        core.getResourceFields().put("secondaryLaunchConfigs", secondary);
        core.getResourceFields().put("unrelatedField", new FieldImpl());
        FileSchemaFactory factory = loadSchemas("schemas/lb-secondary.bin", serialize(List.of(frozen)), new SingleSchemaFactory(core));
        Schema loaded = factory.getSchema("loadBalancerService");
        Field field = loaded.getResourceFields().get("secondaryLaunchConfigs");
        assertNotNull(field); assertEquals(secondary.getType(), field.getType());
        assertTrue(field.isCreate()); assertTrue(field.isUpdate()); assertNotSame(secondary, field);
        assertFalse(loaded.getResourceFields().containsKey("unrelatedField"));
        assertEquals(frozen.getCollectionMethods(), loaded.getCollectionMethods());
        assertEquals(frozen.getResourceMethods(), loaded.getResourceMethods());
    }

    @Test
    public void readonlyLbSecondaryExposureNeverAddsWriteMethods() throws Exception {
        SchemaImpl frozen = schema("loadBalancerService", "loadbalancerservices");
        frozen.setCollectionMethods(new ArrayList<>(List.of("GET")));
        frozen.setResourceMethods(new ArrayList<>(List.of("GET")));
        SchemaImpl core = schema("loadBalancerService", "loadbalancerservices");
        FieldImpl secondary = new FieldImpl(); secondary.setType("array[secondaryLaunchConfig]");
        secondary.setCreate(true); secondary.setUpdate(true);
        secondary.getAttributes().put("extendFrozenSchema", true);
        core.getResourceFields().put("secondaryLaunchConfigs", secondary);
        Schema loaded = loadSchemas("schemas/lb-secondary-readonly.bin", serialize(List.of(frozen)), new SingleSchemaFactory(core)).getSchema("loadBalancerService");
        Field field = loaded.getResourceFields().get("secondaryLaunchConfigs");
        assertNotNull(field); assertFalse(field.isCreate()); assertFalse(field.isUpdate());
        assertEquals(List.of("GET"), loaded.getCollectionMethods());
        assertEquals(List.of("GET"), loaded.getResourceMethods());
        assertTrue(secondary.isCreate()); assertTrue(secondary.isUpdate());
    }

    @Test
    public void existingFrozenLbSecondaryRestrictionsRemainUntouched() throws Exception {
        SchemaImpl frozen = schema("loadBalancerService", "loadbalancerservices");
        FieldImpl original = new FieldImpl(); original.setType("array[secondaryLaunchConfig]");
        original.setCreate(false); original.setUpdate(false);
        frozen.getResourceFields().put("secondaryLaunchConfigs", original);
        SchemaImpl core = schema("loadBalancerService", "loadbalancerservices");
        FieldImpl broader = new FieldImpl(); broader.setType("array[secondaryLaunchConfig]");
        broader.setCreate(true); broader.setUpdate(true); broader.getAttributes().put("extendFrozenSchema", true);
        core.getResourceFields().put("secondaryLaunchConfigs", broader);
        Field loaded = loadSchemas("schemas/lb-secondary-restricted.bin", serialize(List.of(frozen)), new SingleSchemaFactory(core)).getSchema("loadBalancerService").getResourceFields().get("secondaryLaunchConfigs");
        assertFalse(loaded.isCreate()); assertFalse(loaded.isUpdate());
        assertEquals(original.getType(), loaded.getType());
    }

    @Test
    public void secondaryExposureDoesNotExtendOtherFrozenTypesOrMissingCoreFields() throws Exception {
        for (String type : List.of("service", "dnsService", "loadBalancerService")) {
            SchemaImpl frozen = schema(type, type + "s");
            SchemaImpl core = schema(type, type + "s");
            if (!"loadBalancerService".equals(type)) {
                FieldImpl secondary = new FieldImpl(); secondary.setType("array[secondaryLaunchConfig]");
                secondary.getAttributes().put("extendFrozenSchema", true);
                core.getResourceFields().put("secondaryLaunchConfigs", secondary);
            }
            Schema loaded = loadSchemas("schemas/secondary-no-grant-" + type + ".bin", serialize(List.of(frozen)), new SingleSchemaFactory(core)).getSchema(type);
            assertFalse(type, loaded.getResourceFields().containsKey("secondaryLaunchConfigs"));
        }
    }

    @Test
    public void packagedLbRoleSchemasExposeSecondaryWithoutChangingTheirPermissions() throws Exception {
        SchemaImpl core = schema("loadBalancerService", "loadbalancerservices");
        FieldImpl secondary = new FieldImpl();
        secondary.setType("array[secondaryLaunchConfig]");
        secondary.setCreate(true); secondary.setUpdate(true);
        secondary.getAttributes().put("extendFrozenSchema", true);
        core.getResourceFields().put("secondaryLaunchConfigs", secondary);
        Path root = Paths.get("").toAbsolutePath();
        while (root != null && !Files.isRegularFile(root.resolve("resources/content/schema/v1/owner.ser"))) {
            root = root.getParent();
        }
        assertNotNull("Packaged frozen role schemas are required", root);
        for (String role : List.of("owner", "member", "readonly", "restricted", "user", "admin")) {
            String name = "schema/v1/" + role + ".ser";
            byte[] bytes = Files.readAllBytes(root.resolve("resources/content/").resolve(name));
            Schema before = loadSchemas(name, bytes, new EmptySchemaFactory()).getSchema("loadBalancerService");
            Schema after = loadSchemas(name, bytes, new SingleSchemaFactory(core)).getSchema("loadBalancerService");
            if (before == null) {
                assertNull(role + " cannot acquire a new resource type", after);
                continue;
            }
            assertNotNull(role, after);
            Field field = after.getResourceFields().get("secondaryLaunchConfigs");
            assertNotNull(role, field);
            assertEquals(role, "array[secondaryLaunchConfig]", field.getType());
            if (before.getResourceFields().containsKey("secondaryLaunchConfigs")) {
                assertSerializedSchemaEquals(role, before, after);
            } else {
                assertEquals(role, before.getCollectionMethods().contains("POST"), field.isCreate());
                assertEquals(role, before.getResourceMethods().contains("PUT"), field.isUpdate());
                after.getResourceFields().remove("secondaryLaunchConfigs");
                assertSerializedSchemaEquals(role, before, after);
            }
        }
        assertTrue("The parent must remain unchanged", secondary.isCreate());
        assertTrue(secondary.isUpdate());
    }

    private FileSchemaFactory loadSchemas(String resourceName, byte[] bytes, SchemaFactory parent) {
        Thread.currentThread().setContextClassLoader(new ResourceClassLoader(resourceName, bytes));
        FileSchemaFactory factory = factory(resourceName, parent);
        factory.start();
        return factory;
    }

    private void assertOnlyPurposeOptionsChanged(String label, Schema before, Schema after) throws IOException {
        FieldImpl purpose = (FieldImpl) after.getResourceFields().get("purpose");
        List<String> options = purpose.getOptions();
        purpose.setOptions(before.getResourceFields().get("purpose").getOptions());
        assertSerializedSchemaEquals(label, before, after);
        purpose.setOptions(options);
    }

    private void assertSerializedSchemaEquals(String label, Schema before, Schema after) throws IOException {
        assertNotNull(label, after);
        assertTrue(label + " must preserve the serialized contract", Arrays.equals(serialize(List.of(before)), serialize(List.of(after))));
    }

    private static class ResourceClassLoader extends ClassLoader {
        private final String resourceName;
        private final byte[] resource;

        ResourceClassLoader(String resourceName, byte[] resource) {
            this.resourceName = resourceName;
            this.resource = resource;
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            if (resourceName.equals(name)) {
                return new ByteArrayInputStream(resource);
            }
            return super.getResourceAsStream(name);
        }
    }

    private static class EmptySchemaFactory extends AbstractSchemaFactory {
        @Override
        public String getId() {
            return "empty";
        }

        @Override
        public List<Schema> listSchemas() {
            return Collections.emptyList();
        }

        @Override
        public Schema getSchema(Class<?> clz) {
            return null;
        }

        @Override
        public Schema getSchema(String type) {
            return null;
        }

        @Override
        public Class<?> getSchemaClass(String type) {
            return null;
        }

        @Override
        public Schema registerSchema(Object obj) {
            return null;
        }

        @Override
        public Schema parseSchema(String name) {
            return null;
        }
    }

    private static class SingleSchemaFactory extends EmptySchemaFactory {
        private final Schema schema;

        SingleSchemaFactory(Schema schema) {
            this.schema = schema;
        }

        @Override
        public Schema getSchema(String type) {
            return schema.getId().equalsIgnoreCase(type) ? schema : null;
        }
    }
}
