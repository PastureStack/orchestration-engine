package io.cattle.platform.allocator.service.impl;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Date;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import io.cattle.platform.core.model.Instance;
import io.cattle.platform.core.model.Port;
import io.cattle.platform.core.model.tables.records.InstanceRecord;
import io.cattle.platform.core.model.tables.records.PortRecord;
import io.cattle.platform.object.ObjectManager;

import org.junit.Test;

import com.netflix.config.ConfigurationManager;

import io.cattle.platform.eventing.model.EventVO;

public class AllocatorServiceImplTest {

    @Test
    public void removedHistoricalPortsAreExcludedButActiveAndInactivePortsStillReserve() throws Exception {
        PortRecord removed = port(19090, "removed", true);
        PortRecord active = port(22000, "active", false);
        PortRecord inactive = port(23000, "inactive", false);
        PortBindingResourceRequest request = portRequest(Arrays.<Port>asList(removed, active, inactive), false);
        assertEquals("28953", request.getInstanceId());
        assertEquals(2, request.getPortRequests().size());
        assertEquals(Integer.valueOf(22000), request.getPortRequests().get(0).getPublicPort());
        assertEquals(Integer.valueOf(23000), request.getPortRequests().get(1).getPublicPort());
    }

    @Test
    public void allRemovedHistoricalPortsProduceNoNewReservation() throws Exception {
        assertNull(portRequest(Arrays.<Port>asList(port(19090, "removed", true),
                port(19999, "purged", true)), false));
    }

    @Test
    public void explicitPortReleaseStillIncludesTheRemovedRecords() throws Exception {
        PortBindingResourceRequest request = portRequest(
                Arrays.<Port>asList(port(19090, "removed", true)), true);
        assertEquals(1, request.getPortRequests().size());
        assertEquals(Integer.valueOf(19090), request.getPortRequests().get(0).getPublicPort());
    }

    private PortRecord port(int number, String state, boolean removed) {
        PortRecord port = new PortRecord();
        port.setPrivatePort(number);
        port.setPublicPort(number);
        port.setProtocol("tcp");
        port.setState(state);
        if (removed) {
            port.setRemoved(new Date());
        }
        return port;
    }

    private PortBindingResourceRequest portRequest(final List<Port> ports, boolean explicitRelease) throws Exception {
        AllocatorServiceImpl allocator = new AllocatorServiceImpl();
        allocator.objectManager = (ObjectManager) Proxy.newProxyInstance(ObjectManager.class.getClassLoader(),
                new Class<?>[] {ObjectManager.class}, (proxy, method, arguments) -> {
                    if ("children".equals(method.getName())) {
                        return ports; // Actual contract includes removed historical children.
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        InstanceRecord instance = new InstanceRecord();
        instance.setId(28953L);
        instance.setUuid("retained-sidekick");
        final String key = "port.scheduler.image.version";
        Object previous = ConfigurationManager.getConfigInstance().getProperty(key);
        ConfigurationManager.getConfigInstance().setProperty(key, "v0.7.5");
        try {
            Method method;
            Object[] arguments;
            if (explicitRelease) {
                method = AllocatorServiceImpl.class.getDeclaredMethod("populateResourceRequestFromInstanceForPort",
                        Instance.class, String.class, String.class, String.class, List.class);
                arguments = new Object[] {instance, "portReservation", "portPool", "v0.8.0", ports};
            } else {
                method = AllocatorServiceImpl.class.getDeclaredMethod("populateResourceRequestFromInstance",
                        Instance.class, String.class, String.class, String.class);
                arguments = new Object[] {instance, "portReservation", "portPool", "v0.8.0"};
            }
            method.setAccessible(true);
            return (PortBindingResourceRequest) method.invoke(allocator, arguments);
        } finally {
            if (previous == null) {
                ConfigurationManager.getConfigInstance().clearProperty(key);
            } else {
                ConfigurationManager.getConfigInstance().setProperty(key, previous);
            }
        }
    }

    @Test
    public void portSchedulerVersionReadsDynamicConfigThroughWrapper() {
        final String key = "port.scheduler.image.version";

        try {
            ConfigurationManager.getConfigInstance().setProperty(key, "v0.7.5");

            AllocatorServiceImpl allocator = new AllocatorServiceImpl();
            assertTrue(allocator.useLegacyPortAllocation("v0.6.9"));
            assertFalse(allocator.useLegacyPortAllocation("v0.7.5"));
        } finally {
            if (ConfigurationManager.getConfigInstance().containsKey(key)) {
                ConfigurationManager.getConfigInstance().clearProperty(key);
            }
        }
    }

    @Test
    public void recognizesPastureStackAndPersistedSchedulerImageNames() {
        AllocatorServiceImpl allocator = new AllocatorServiceImpl();

        assertTrue(allocator.isSchedulerImage("ghcr.io/pasturestack/resource-scheduler"));
        assertTrue(allocator.isSchedulerImage("rancher/scheduler"));
        assertFalse(allocator.isSchedulerImage("example.invalid/custom-scheduler"));
    }

    @Test
    public void extractsResourceRequestsThroughCheckedBoundary() {
        AllocatorServiceImpl allocator = new AllocatorServiceImpl();
        PortBindingResourceRequest request = new PortBindingResourceRequest();

        List<ResourceRequest> requests = allocator.extractResourceRequests(schedulerEventWithRequests(request));

        assertSame(request, requests.get(0));
    }

    @Test
    public void returnsNullForMissingResourceRequests() {
        AllocatorServiceImpl allocator = new AllocatorServiceImpl();

        assertNull(allocator.extractResourceRequests(schedulerEventWithRequests()));
    }

    @Test(expected = ClassCastException.class)
    public void rejectsNonResourceRequestEntries() {
        AllocatorServiceImpl allocator = new AllocatorServiceImpl();
        Map<String, Object> schedulerRequest = new HashMap<String, Object>();
        schedulerRequest.put("resourceRequests", Arrays.<Object>asList("not-a-resource-request"));

        allocator.extractResourceRequests(schedulerEventWithSchedulerRequest(schedulerRequest));
    }

    @Test
    public void convertsPortReservationsThroughCheckedBoundary() {
        AllocatorServiceImpl allocator = new AllocatorServiceImpl();
        Map<String, Object> reservation = new LinkedHashMap<String, Object>();
        reservation.put("instanceID", "1i1");
        reservation.put("allocatedIPs", Arrays.asList("10.42.0.10"));

        List<Map<String, Object>> result = allocator.portReservationList(Arrays.<Object>asList(reservation));

        assertEquals(1, result.size());
        assertEquals("1i1", result.get(0).get("instanceID"));
        assertEquals(Arrays.asList("10.42.0.10"), result.get(0).get("allocatedIPs"));
    }

    @Test
    public void returnsNullForMissingPortReservations() {
        AllocatorServiceImpl allocator = new AllocatorServiceImpl();

        assertNull(allocator.portReservationList(null));
    }

    @Test(expected = ClassCastException.class)
    public void rejectsNonMapPortReservationEntries() {
        AllocatorServiceImpl allocator = new AllocatorServiceImpl();

        allocator.portReservationList(Arrays.<Object>asList("not-a-map"));
    }

    @Test(expected = ClassCastException.class)
    public void rejectsNonStringPortReservationKeys() {
        AllocatorServiceImpl allocator = new AllocatorServiceImpl();
        Map<Object, Object> reservation = new LinkedHashMap<Object, Object>();
        reservation.put(Integer.valueOf(1), "bad-key");

        allocator.portReservationList(Arrays.<Object>asList(reservation));
    }

    @Test
    public void convertsSchedulerHostsThroughCheckedBoundary() {
        AllocatorServiceImpl allocator = new AllocatorServiceImpl();

        List<String> hosts = allocator.stringList(Arrays.<Object>asList("host-a", "host-b"));

        assertEquals(Arrays.asList("host-a", "host-b"), hosts);
    }

    @Test
    public void returnsNullForMissingSchedulerHosts() {
        AllocatorServiceImpl allocator = new AllocatorServiceImpl();

        assertNull(allocator.stringList(null));
    }

    @Test(expected = ClassCastException.class)
    public void rejectsNonStringSchedulerHosts() {
        AllocatorServiceImpl allocator = new AllocatorServiceImpl();

        allocator.stringList(Arrays.<Object>asList("host-a", Long.valueOf(1)));
    }

    private EventVO<Map<String, Object>> schedulerEventWithRequests(ResourceRequest... requests) {
        Map<String, Object> schedulerRequest = new HashMap<String, Object>();
        if (requests.length > 0) {
            schedulerRequest.put("resourceRequests", Arrays.asList(requests));
        }
        return schedulerEventWithSchedulerRequest(schedulerRequest);
    }

    private EventVO<Map<String, Object>> schedulerEventWithSchedulerRequest(Map<String, Object> schedulerRequest) {
        Map<String, Object> data = new HashMap<String, Object>();
        data.put("schedulerRequest", schedulerRequest);
        return EventVO.<Map<String, Object>>newEvent("scheduler.prioritize").withData(data);
    }
}
