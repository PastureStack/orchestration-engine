package io.cattle.platform.schema.processor;

import static org.junit.Assert.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.ibuildthecloud.gdapi.factory.SchemaFactory;
import io.github.ibuildthecloud.gdapi.factory.impl.SchemaFactoryImpl;
import io.github.ibuildthecloud.gdapi.id.IdFormatter;
import io.github.ibuildthecloud.gdapi.model.Action;
import io.github.ibuildthecloud.gdapi.model.Field;
import io.github.ibuildthecloud.gdapi.model.impl.FieldImpl;
import io.github.ibuildthecloud.gdapi.model.impl.SchemaImpl;
import io.github.ibuildthecloud.gdapi.model.impl.WrappedResource;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import org.junit.Test;

/** Exercise the shipped v2 overlays and formatter, not the frozen v1 snapshots. */
public class LoadBalancerSecondarySchemaAuthorizationTest {
    private final ObjectMapper json = new ObjectMapper();
    private final SchemaFactory factory = new SchemaFactoryImpl() {
        @Override
        public SchemaImpl getSchema(String type) {
            if (!"secondaryLaunchConfig".equals(type)) return (SchemaImpl) super.getSchema(type);
            SchemaImpl child = new SchemaImpl();
            child.setId(type);
            for (String name : List.of("name", "imageUuid")) {
                FieldImpl field = new FieldImpl();
                field.setName(name);
                field.setType("string");
                child.getResourceFields().put(name, field);
            }
            return child;
        }
    };
    private final IdFormatter ids = (IdFormatter) Proxy.newProxyInstance(
            IdFormatter.class.getClassLoader(), new Class<?>[] {IdFormatter.class},
            (proxy, method, args) -> "formatId".equals(method.getName()) ? args[1] : null);

    private Path root() {
        Path root = Paths.get("").toAbsolutePath();
        while (root != null && !Files.isRegularFile(root.resolve("resources/content/schema/user/user-auth.json")))
            root = root.getParent();
        assertNotNull("The packaged authorization resources must be present", root);
        return root.resolve("resources/content/schema");
    }

    private Map<String, Object> permissions(String path) throws Exception {
        Map<?, ?> document = json.readValue(root().resolve(path).toFile(), Map.class);
        Map<String, Object> permissions = new LinkedHashMap<>();
        ((Map<?, ?>) document.get("authorize")).forEach((key, value) -> permissions.put(key.toString(), value));
        return permissions;
    }

    private void apply(SchemaImpl schema, boolean historical, String... paths) throws Exception {
        AuthOverlayPostProcessor processor = new AuthOverlayPostProcessor();
        for (String path : paths) {
            Map<String, Object> permissions = permissions(path);
            if (historical && "user/user-auth.json".equals(path))
                permissions.put("loadBalancerService.secondaryLaunchConfigs", "");
            processor.load(permissions);
        }
        assertSame(schema, processor.postProcessRegister(schema, factory));
        processor.postProcess(schema, factory);
    }

    private SchemaImpl schema(String type) throws Exception {
        SchemaImpl schema = new SchemaImpl();
        schema.setId(type);
        for (String name : List.of("name", "state", "launchConfig", "lbConfig", "secondaryLaunchConfigs")) {
            FieldImpl field = new FieldImpl();
            field.setName(name);
            field.setType("string");
            field.setCreate(true);
            field.setUpdate(true);
            schema.getResourceFields().put(name, field);
        }
        Map<?, ?> base = json.readValue(root().resolve("base/loadBalancerService.json").toFile(), Map.class);
        Map<?, ?> fields = (Map<?, ?>) base.get("resourceFields");
        Map<?, ?> secondary = (Map<?, ?>) fields.get("secondaryLaunchConfigs");
        assertNotNull("The typed core field is also required", secondary);
        ((FieldImpl) schema.getResourceFields().get("secondaryLaunchConfigs")).setType((String) secondary.get("type"));
        for (String action : List.of("upgrade", "rollback", "finishupgrade"))
            schema.getResourceActions().put(action, new Action("inServiceUpgradeStrategy", "service"));
        return schema;
    }

    private SchemaImpl projected(String role, boolean historical) throws Exception {
        SchemaImpl schema = schema("loadBalancerService");
        if ("admin".equals(role)) apply(schema, historical, "user/user-auth.json", "admin/admin-auth.json");
        else if ("user".equals(role)) apply(schema, historical, "user/user-auth.json");
        else {
            apply(schema, historical, "user/user-auth.json", "project/project-auth.json");
            if ("owner".equals(role)) apply(schema, historical, "owner/owner-auth.json");
            if ("restricted".equals(role)) apply(schema, historical, "restricted-user/restricted-user.json");
            if ("readonly".equals(role)) {
                NotWritablePostProcessor readonly = new NotWritablePostProcessor();
                readonly.postProcessRegister(schema, factory);
                readonly.postProcess(schema, factory);
                apply(schema, historical, "read-user/read-user.json");
            }
        }
        return schema;
    }

    private Map<String, Object> response(SchemaImpl schema, List<?> secondary) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", "balancer");
        values.put("secondaryLaunchConfigs", secondary);
        return new WrappedResource(ids, factory, schema, null, values, null, "GET").getFields();
    }

    @Test
    public void shippedV2RoleOverlaysExposeCanonicalSecondaryWithoutAddingWriteAuthority() throws Exception {
        for (String role : List.of("user", "admin", "member", "owner", "restricted", "readonly")) {
            SchemaImpl before = projected(role, true), after = projected(role, false);
            assertFalse(role, before.getResourceFields().containsKey("secondaryLaunchConfigs"));
            Field field = after.getResourceFields().get("secondaryLaunchConfigs");
            assertNotNull(role, field);
            assertEquals("array[secondaryLaunchConfig]", field.getType());
            assertFalse(role, field.isCreate());
            assertFalse(role, field.isUpdate());
            assertFalse(role, field.isReadOnCreateOnly());
            after.getResourceFields().remove("secondaryLaunchConfigs");
            assertEquals(role, json.writeValueAsString(before), json.writeValueAsString(after));
        }
    }

    @Test
    public void actualV2FormatterRetainsNonemptyPersistedSidekickForEveryReadableRole() throws Exception {
        List<?> secondary = List.of(Map.of("type", "secondaryLaunchConfig", "name", "qa-protocol-sentinel",
                "imageUuid", "docker:busybox:1.37.0"));
        for (String role : List.of("user", "admin", "member", "owner", "restricted", "readonly")) {
            assertFalse(response(projected(role, true), secondary).containsKey("secondaryLaunchConfigs"));
            assertEquals(role, secondary, response(projected(role, false), secondary).get("secondaryLaunchConfigs"));
        }
    }

    @Test
    public void emptyAndNullCanonicalSecondaryRemainDistinctAndNeverBorrowUpgradeHistory() throws Exception {
        assertEquals(List.of(), response(projected("owner", false), List.of()).get("secondaryLaunchConfigs"));
        Map<String, Object> absent = response(projected("owner", false), null);
        assertTrue(absent.containsKey("secondaryLaunchConfigs"));
        assertNull(absent.get("secondaryLaunchConfigs"));
    }

    @Test
    public void explicitDenyForOtherServiceKindsAndReadonlyMethodsRemainUntouched() throws Exception {
        for (String type : List.of("dnsService", "externalService", "kubernetesService", "composeService")) {
            SchemaImpl schema = schema(type);
            apply(schema, false, "user/user-auth.json", "project/project-auth.json");
            assertFalse(type, schema.getResourceFields().containsKey("secondaryLaunchConfigs"));
        }
        SchemaImpl readonly = projected("readonly", false);
        assertEquals(List.of("GET"), readonly.getCollectionMethods());
        assertEquals(List.of("GET"), readonly.getResourceMethods());
        assertTrue(readonly.getResourceActions().isEmpty());
    }

    @Test
    public void authorizationAmendmentIsExactlyOneReadOnlyField() throws Exception {
        Map<String, Object> current = permissions("user/user-auth.json");
        assertEquals("r", current.get("loadBalancerService.secondaryLaunchConfigs"));
        for (String type : List.of("dnsService", "externalService", "kubernetesService", "composeService"))
            assertEquals(type, "", current.get(type + ".secondaryLaunchConfigs"));
        assertEquals("cr", current.get("inServiceUpgradeStrategy.secondaryLaunchConfigs"));
    }
}
