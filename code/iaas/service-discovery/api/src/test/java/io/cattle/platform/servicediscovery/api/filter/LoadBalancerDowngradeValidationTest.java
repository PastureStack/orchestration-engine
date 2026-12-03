package io.cattle.platform.servicediscovery.api.filter;

import static org.junit.Assert.*;
import io.cattle.platform.core.addon.InServiceUpgradeStrategy;
import io.cattle.platform.core.model.Service;
import io.cattle.platform.core.model.tables.records.ServiceRecord;
import io.cattle.platform.object.util.DataAccessor;
import io.github.ibuildthecloud.gdapi.exception.ClientVisibleException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class LoadBalancerDowngradeValidationTest {
    private static final String IMAGE = "docker:ghcr.io/pasturestack/load-balancer-service:";

    @Test
    public void staleUpgradeCannotOverwriteTheNewerCurrentImage() {
        ServiceRecord service = new ServiceRecord();
        service.setKind("loadBalancerService");
        service.setData(new HashMap<>());
        DataAccessor.setField(service, "launchConfig", Map.of("imageUuid", IMAGE + "v0.9.37"));
        InServiceUpgradeStrategy strategy = new InServiceUpgradeStrategy();
        strategy.setLaunchConfig(Map.of("imageUuid", IMAGE + "v0.9.35"));
        AtomicInteger laterChecks = new AtomicInteger();
        ServiceUpgradeValidationFilter filter = isolated(laterChecks);
        try {
            filter.validate(service, strategy);
            fail("a stale client must not downgrade the current managed image");
        } catch (ClientVisibleException expected) {
            assertNotNull(expected.getApiError());
            assertEquals("InvalidOption", expected.getApiError().getCode());
            assertEquals(422, expected.getApiError().getStatus());
            assertTrue(expected.getApiError().getMessage().contains("older image"));
        }
        assertEquals(0, laterChecks.get());
        assertEquals(IMAGE + "v0.9.37", DataAccessor.fieldMap(service, "launchConfig").get("imageUuid"));
    }

    @Test
    public void genuineUpgradeAndSameImageConfigurationChangeRetainNativeValidation() {
        for (String image : new String[] {"v0.9.35", "v0.9.37"}) {
            ServiceRecord service = new ServiceRecord();
            service.setKind("loadBalancerService");
            service.setData(new HashMap<>());
            DataAccessor.setField(service, "launchConfig", Map.of("imageUuid", IMAGE + image));
            InServiceUpgradeStrategy strategy = new InServiceUpgradeStrategy();
            strategy.setLaunchConfig(Map.of("imageUuid", IMAGE + "v0.9.37"));
            AtomicInteger checks = new AtomicInteger();
            isolated(checks).validate(service, strategy);
            assertEquals(3, checks.get());
        }
    }

    @Test
    public void ordinaryServiceVersionSelectionIsNotChangedByTheLbRule() {
        ServiceRecord service = new ServiceRecord();
        service.setKind("service");
        service.setData(new HashMap<>());
        DataAccessor.setField(service, "launchConfig", Map.of("imageUuid", IMAGE + "v0.9.37"));
        InServiceUpgradeStrategy strategy = new InServiceUpgradeStrategy();
        strategy.setLaunchConfig(Map.of("imageUuid", IMAGE + "v0.9.35"));
        AtomicInteger checks = new AtomicInteger();
        isolated(checks).validate(service, strategy);
        assertEquals(3, checks.get());
    }

    private static ServiceUpgradeValidationFilter isolated(AtomicInteger checks) {
        return new ServiceUpgradeValidationFilter() {
            @Override protected void assertUpgradeStrategyAllowed(Service s, InServiceUpgradeStrategy strategy) { checks.incrementAndGet(); }
            @Override protected void assertUpgradePortsAvailable(Service s, InServiceUpgradeStrategy strategy) { checks.incrementAndGet(); }
            @Override protected void assertUpgradeVolumesAvailable(Service s, InServiceUpgradeStrategy strategy) { checks.incrementAndGet(); }
        };
    }
}
