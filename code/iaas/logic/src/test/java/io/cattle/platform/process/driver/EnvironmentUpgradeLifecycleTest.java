package io.cattle.platform.process.driver;

import static io.cattle.platform.core.model.tables.ServiceTable.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import com.netflix.config.ConfigurationManager;
import io.cattle.platform.core.addon.InServiceUpgradeStrategy;
import io.cattle.platform.core.constants.ServiceConstants;
import io.cattle.platform.core.dao.LoadBalancerInfoDao;
import io.cattle.platform.core.model.Service;
import io.cattle.platform.core.model.tables.records.AccountRecord;
import io.cattle.platform.core.model.tables.records.ServiceRecord;
import io.cattle.platform.object.ObjectManager;
import io.cattle.platform.object.process.ObjectProcessManager;
import io.cattle.platform.object.resource.ResourceMonitor;
import io.cattle.platform.object.util.DataAccessor;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

public class EnvironmentUpgradeLifecycleTest {
    private static final String IMAGE = "docker:ghcr.io/pasturestack/load-balancer-service:";
    private Object oldTarget;
    private Object oldRecommendation;

    @Before public void target() {
        oldTarget = ConfigurationManager.getConfigInstance().getProperty("lb.instance.image.uuid");
        oldRecommendation = ConfigurationManager.getConfigInstance().getProperty("lb.instance.image.upgrade");
        ConfigurationManager.getConfigInstance().clearProperty("lb.instance.image.upgrade");
        ConfigurationManager.getConfigInstance().setProperty("lb.instance.image.uuid", IMAGE + "v0.9.37");
    }

    @After public void restore() {
        if (oldRecommendation == null) ConfigurationManager.getConfigInstance().clearProperty("lb.instance.image.upgrade");
        else ConfigurationManager.getConfigInstance().setProperty("lb.instance.image.upgrade", oldRecommendation);
        if (oldTarget == null) ConfigurationManager.getConfigInstance().clearProperty("lb.instance.image.uuid");
        else ConfigurationManager.getConfigInstance().setProperty("lb.instance.image.uuid", oldTarget);
    }

    private static ServiceRecord service(String image, String state) {
        ServiceRecord service = new ServiceRecord();
        service.setId(1L); service.setAccountId(99L); service.setKind("loadBalancerService");
        service.setState(state); service.setData(new HashMap<>());
        DataAccessor.setField(service, "launchConfig", Map.of("imageUuid", image,
            "ports", List.of("18080:80/tcp"), "environment", Map.of("KEEP", "data"),
            "labels", Map.of("operator", "keep"), "dataVolumes", List.of("/qa-data:/data")));
        DataAccessor.setField(service, "secondaryLaunchConfigs", List.of(Map.of("name", "sidecar", "imageUuid", "docker:example/sidecar:1")));
        return service;
    }

    private static EnvironmentUpgrade handler(Service service, ObjectManager objects,
            ObjectProcessManager processes, ResourceMonitor monitor) {
        EnvironmentUpgrade handler = new EnvironmentUpgrade();
        handler.objMgr = objects; handler.setObjectManager(objects);
        handler.setObjectProcessManager(processes); handler.resourceMonitor = monitor;
        handler.lbDao = mock(LoadBalancerInfoDao.class);
        when(objects.find(Service.class, SERVICE.REMOVED, null, SERVICE.ACCOUNT_ID, 99L,
            SERVICE.KIND, ServiceConstants.KIND_LOAD_BALANCER_SERVICE)).thenReturn(List.of(service));
        when(objects.reload(service)).thenReturn(service);
        return handler;
    }

    private static AccountRecord environment() {
        AccountRecord env = new AccountRecord(); env.setId(99L); return env;
    }

    @Test public void newerPinnedCustomAndEqualImagesAreNeverScheduledOrWaited() {
        for (String image : List.of(IMAGE + "v0.9.38", IMAGE + "v0.9.37", IMAGE + "v0.9.36@sha256:" + "a".repeat(64),
                "docker:registry.example/custom/lb:v0.9.35", IMAGE + "latest")) {
            ObjectManager objects = mock(ObjectManager.class);
            ObjectProcessManager processes = mock(ObjectProcessManager.class);
            ResourceMonitor monitor = mock(ResourceMonitor.class);
            ServiceRecord service = service(image, "active");
            EnvironmentUpgrade handler = handler(service, objects, processes, monitor);
            handler.upgradeServices(environment());
            verifyNoInteractions(processes, monitor, handler.lbDao);
            verify(objects, never()).setFields(any(), anyMap());
            assertEquals(image, DataAccessor.fieldMap(service, "launchConfig").get("imageUuid"));
        }
    }

    @Test public void nativeImageUpgradePreservesRollbackPrimarySecondaryAndServiceSettings() {
        for (String state : List.of("active", "inactive")) {
            ObjectManager objects = mock(ObjectManager.class);
            ObjectProcessManager processes = mock(ObjectProcessManager.class);
            ResourceMonitor monitor = mock(ResourceMonitor.class);
            ServiceRecord service = service(IMAGE + "v0.9.36", state);
            Map<String, Object> oldConfig = new HashMap<>(DataAccessor.fieldMap(service, "launchConfig"));
            EnvironmentUpgrade handler = handler(service, objects, processes, monitor);
            handler.upgradeServices(environment());
            @SuppressWarnings("unchecked") ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
            verify(processes).scheduleProcessInstanceAsync(eq(ServiceConstants.PROCESS_SERVICE_UPGRADE), eq(service), params.capture());
            InServiceUpgradeStrategy strategy = (InServiceUpgradeStrategy) params.getValue().get("inServiceStrategy");
            assertNotNull(strategy);
            assertEquals(oldConfig, strategy.getPreviousLaunchConfig());
            assertEquals(oldConfig, DataAccessor.fieldMap(service, "launchConfig"));
            Map<?, ?> next = (Map<?, ?>) strategy.getLaunchConfig();
            assertEquals(IMAGE + "v0.9.37", next.get("imageUuid"));
            for (String key : List.of("ports", "environment", "labels", "dataVolumes")) assertEquals(oldConfig.get(key), next.get(key));
            assertEquals(strategy.getPreviousSecondaryLaunchConfigs(), strategy.getSecondaryLaunchConfigs());
            assertEquals(1, strategy.getSecondaryLaunchConfigs().size());
            verify(objects, never()).setFields(any(), anyMap());
            verifyNoInteractions(handler.lbDao);
            verify(monitor).waitForState(service, state);
        }
    }

    @Test public void packagedRecommendationOverridesOnlyTheUpgradeTargetAndKeepsCreationDefault() {
        ConfigurationManager.getConfigInstance().setProperty("lb.instance.image.uuid", IMAGE + "v0.9.35");
        ConfigurationManager.getConfigInstance().setProperty("lb.instance.image.upgrade", IMAGE.substring("docker:".length()) + "v0.9.38");
        ObjectManager objects = mock(ObjectManager.class);
        ObjectProcessManager processes = mock(ObjectProcessManager.class);
        ServiceRecord service = service(IMAGE + "v0.9.36", "active");
        EnvironmentUpgrade handler = handler(service, objects, processes, mock(ResourceMonitor.class));
        handler.upgradeServices(environment());
        @SuppressWarnings("unchecked") ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(processes).scheduleProcessInstanceAsync(eq(ServiceConstants.PROCESS_SERVICE_UPGRADE), eq(service), params.capture());
        InServiceUpgradeStrategy strategy = (InServiceUpgradeStrategy) params.getValue().get("inServiceStrategy");
        assertEquals(IMAGE + "v0.9.38", ((Map<?, ?>) strategy.getLaunchConfig()).get("imageUuid"));
        assertEquals(IMAGE + "v0.9.35", ConfigurationManager.getConfigInstance().getProperty("lb.instance.image.uuid"));
    }

    @Test public void recommendationIsCapturedBeforeScanningAndCannotChangeIntoADowngrade() {
        ConfigurationManager.getConfigInstance().setProperty("lb.instance.image.upgrade", IMAGE + "v0.9.38");
        ObjectManager objects = mock(ObjectManager.class);
        ObjectProcessManager processes = mock(ObjectProcessManager.class);
        ServiceRecord service = service(IMAGE + "v0.9.36", "active");
        EnvironmentUpgrade handler = handler(service, objects, processes, mock(ResourceMonitor.class));
        when(objects.find(Service.class, SERVICE.REMOVED, null, SERVICE.ACCOUNT_ID, 99L,
            SERVICE.KIND, ServiceConstants.KIND_LOAD_BALANCER_SERVICE)).thenAnswer(invocation -> {
                ConfigurationManager.getConfigInstance().setProperty("lb.instance.image.upgrade", IMAGE + "v0.9.35");
                return List.of(service);
            });
        handler.upgradeServices(environment());
        @SuppressWarnings("unchecked") ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(processes).scheduleProcessInstanceAsync(eq(ServiceConstants.PROCESS_SERVICE_UPGRADE), eq(service), params.capture());
        InServiceUpgradeStrategy strategy = (InServiceUpgradeStrategy) params.getValue().get("inServiceStrategy");
        assertEquals(IMAGE + "v0.9.38", ((Map<?, ?>) strategy.getLaunchConfig()).get("imageUuid"));
        assertEquals(IMAGE + "v0.9.36", ((Map<?, ?>) strategy.getPreviousLaunchConfig()).get("imageUuid"));
    }

    @Test public void transitioningServiceIsNotScheduledAndCannotLeaveAnImpossibleWait() {
        ObjectManager objects = mock(ObjectManager.class);
        ObjectProcessManager processes = mock(ObjectProcessManager.class);
        ResourceMonitor monitor = mock(ResourceMonitor.class);
        EnvironmentUpgrade handler = handler(service(IMAGE + "v0.9.36", "upgrading"), objects, processes, monitor);
        handler.upgradeServices(environment());
        verifyNoInteractions(processes, monitor, handler.lbDao);
    }
}
