package io.cattle.platform.servicediscovery.process;

import static org.junit.Assert.*;

import io.cattle.platform.allocator.service.AllocatorService;
import io.cattle.platform.core.constants.CommonStatesConstants;
import io.cattle.platform.core.constants.InstanceConstants;
import io.cattle.platform.core.constants.PortConstants;
import io.cattle.platform.core.constants.ServiceConstants;
import io.cattle.platform.core.model.*;
import io.cattle.platform.core.model.tables.records.InstanceRecord;
import io.cattle.platform.core.model.tables.records.PortRecord;
import io.cattle.platform.core.model.tables.records.ServiceRecord;
import io.cattle.platform.core.model.tables.records.ServiceExposeMapRecord;
import io.cattle.platform.engine.process.ExitReason;
import io.cattle.platform.engine.process.ProcessState;
import io.cattle.platform.eventing.EventService;
import io.cattle.platform.object.ObjectManager;
import io.cattle.platform.object.util.DataAccessor;
import io.cattle.platform.servicediscovery.api.dao.ServiceExposeMapDao;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.*;

import org.junit.Test;

public class LoadBalancerSidekickPortCleanupTest {
    @Test
    public void historicalSidekickRestartUsesNativePortRemovalWithoutReleasingPrimary() {
        Harness h = new Harness();
        assertNull(DataAccessor.fieldString(h.child, ServiceConstants.FIELD_VERSION));
        h.run();
        assertEquals(Arrays.asList(h.copied), h.removed);
        assertEquals(Arrays.asList(h.copied), h.released);
        assertSame(h.child, h.releasedOwner);
        assertEquals(Arrays.asList("22000:22000/tcp"), DataAccessor.fieldStringList(h.child, InstanceConstants.FIELD_PORTS));
        assertNull(h.owner.getRemoved());
        assertEquals(CommonStatesConstants.ACTIVE, h.owner.getState());
        assertEquals(1, h.invalidations);
        assertEquals("old", h.config.get("version"));
        assertFalse(h.config.containsKey("ports"));
    }

    @Test
    public void cleanupIsIdempotentAfterLegacyCopiesAreRemoved() {
        Harness h = new Harness();h.run();h.run();
        assertEquals(1, h.removed.size());
        assertEquals(1, h.invalidations);
    }

    @Test
    public void declaredSidekickPortAndIndependentPortsAreRetained() {
        Harness h = new Harness();h.config.put("ports", Arrays.asList("19090:19090/tcp"));h.run();
        assertTrue(h.removed.isEmpty());assertTrue(h.released.isEmpty());assertEquals(0,h.invalidations);
    }

    @Test
    public void wrongLaunchConfigVersionCannotRepairAnotherSnapshot() {
        Harness h = new Harness();h.config.put("version","new");h.run();assertTrue(h.removed.isEmpty());
        h=new Harness();DataAccessor.setField(h.child,"version","new");h.run();assertEquals(1,h.removed.size());
        h=new Harness();h.child.setVersion("unknown");DataAccessor.setField(h.child,"version","old");h.run();assertTrue(h.removed.isEmpty());
    }

    @Test
    public void unmanagedForeignAndOrdinaryServiceInstancesRemainUntouched() {
        Harness h = new Harness();h.childMap.setManaged(false);h.run();assertTrue(h.removed.isEmpty());
        h=new Harness();h.service.setAccountId(99L);h.run();assertTrue(h.removed.isEmpty());
        h=new Harness();h.service.setKind("service");h.run();assertTrue(h.removed.isEmpty());
        h=new Harness();h.parentMap.setManaged(false);h.run();assertTrue(h.removed.isEmpty());
    }

    @Test
    public void missingOrStoppedNetworkOwnerDoesNotAuthorizePortRemoval() {
        Harness h = new Harness();h.parent.setState(InstanceConstants.STATE_STOPPED);h.run();assertTrue(h.removed.isEmpty());
        h=new Harness();h.parent.setAccountId(99L);h.run();assertTrue(h.removed.isEmpty());
        h=new Harness();h.child.setNetworkContainerId(null);h.run();assertTrue(h.removed.isEmpty());
    }

    @Test
    public void protocolAndBindAddressArePartOfPortOwnership() {
        PortRecord child=port(1L,19090,"udp"), parent=port(2L,19090,"tcp");
        assertTrue(LoadBalancerSidekickPortCleanup.staleInheritedPorts(Arrays.<Port>asList(child),Arrays.<Port>asList(parent),Collections.<String>emptyList()).isEmpty());
        child.setProtocol("tcp");DataAccessor.setField(child,PortConstants.FIELD_BIND_ADDR,"127.0.0.2");
        DataAccessor.setField(parent,PortConstants.FIELD_BIND_ADDR,"127.0.0.1");
        assertTrue(LoadBalancerSidekickPortCleanup.staleInheritedPorts(Arrays.<Port>asList(child),Arrays.<Port>asList(parent),Collections.<String>emptyList()).isEmpty());
        DataAccessor.setField(parent,PortConstants.FIELD_BIND_ADDR,null);
        DataAccessor.setField(child,PortConstants.FIELD_BIND_ADDR,"::");
        assertTrue(LoadBalancerSidekickPortCleanup.staleInheritedPorts(Arrays.<Port>asList(child),Arrays.<Port>asList(parent),Collections.<String>emptyList()).isEmpty());
    }

    @Test
    public void removedChildOrInactiveParentCannotProduceARepair() {
        PortRecord child=port(1L,19090,"tcp"), parent=port(2L,19090,"tcp");parent.setState("inactive");
        assertTrue(LoadBalancerSidekickPortCleanup.staleInheritedPorts(Arrays.<Port>asList(child),Arrays.<Port>asList(parent),Collections.<String>emptyList()).isEmpty());
        parent.setState("active");child.setRemoved(new Date());
        assertTrue(LoadBalancerSidekickPortCleanup.staleInheritedPorts(Arrays.<Port>asList(child),Arrays.<Port>asList(parent),Collections.<String>emptyList()).isEmpty());
    }

    @Test
    public void anotherDeploymentUnitCannotAuthorizePortRemoval() {
        Harness h=new Harness();h.parent.setDeploymentUnitUuid("other");h.run();assertTrue(h.removed.isEmpty());
    }

    @Test
    public void internalOnlyExposedPortIsNotALegacyPublishedPortCopy() {
        PortRecord child=port(1L,19090,"tcp"),parent=port(2L,19090,"tcp");
        child.setPublicPort(null);parent.setPublicPort(null);
        assertTrue(LoadBalancerSidekickPortCleanup.staleInheritedPorts(Arrays.<Port>asList(child),Arrays.<Port>asList(parent),Collections.<String>emptyList()).isEmpty());
    }

    static PortRecord port(long id,int number,String protocol) {
        PortRecord p=new PortRecord();p.setId(id);p.setPrivatePort(number);p.setPublicPort(number);p.setProtocol(protocol);p.setState("active");return p;
    }

    static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},handler));
    }

    static class Harness extends LoadBalancerSidekickPortCleanup {
        final InstanceRecord child=new InstanceRecord(),parent=new InstanceRecord();
        final ServiceRecord service=new ServiceRecord();
        final ServiceExposeMapRecord childMap=new ServiceExposeMapRecord(),parentMap=new ServiceExposeMapRecord();
        final PortRecord copied=port(1L,19090,"tcp"),owner=port(2L,19090,"tcp"),independent=port(3L,22000,"tcp");
        final Map<String,Object> config=new HashMap<>();
        final List<Port> removed=new ArrayList<>(),released=new ArrayList<>();
        Instance releasedOwner;int invalidations;
        Harness() {
            child.setId(10L);child.setAccountId(5L);child.setKind("container");child.setNetworkContainerId(11L);
            parent.setId(11L);parent.setAccountId(5L);parent.setState("running");
            child.setDeploymentUnitUuid("unit");parent.setDeploymentUnitUuid("unit");
            service.setId(12L);service.setAccountId(5L);service.setKind("loadBalancerService");
            DataAccessor.setField(owner,PortConstants.FIELD_BIND_ADDR,"0.0.0.0");
            childMap.setManaged(true);childMap.setServiceId(12L);parentMap.setManaged(true);parentMap.setServiceId(12L);
            DataAccessor.setField(child,"labels",Collections.singletonMap(ServiceConstants.LABEL_SERVICE_LAUNCH_CONFIG,"sentinel"));
            child.setVersion("old");
            config.put("name","sentinel");config.put("version","old");
            DataAccessor.setField(service,"secondaryLaunchConfigs",Arrays.asList(config));
            expMapDao=proxy(ServiceExposeMapDao.class,(p,m,a)-> {
                if(m.getName().equals("findInstanceExposeMap"))return childMap;
                if(m.getName().equals("getServiceInstanceMap"))return parentMap;
                throw new AssertionError(m.getName());
            });
            objectManager=proxy(ObjectManager.class,(p,m,a)-> {
                if(m.getName().equals("loadResource"))return a[0]==Service.class?service:parent;
                if(m.getName().equals("children"))return a[0]==child?Arrays.<Port>asList(copied,independent):Arrays.<Port>asList(owner);
                if(m.getName().equals("setFields")) {DataAccessor.setField(child,(String)a[1],((Object[])a[2])[0]);return child;}
                throw new AssertionError(m.getName());
            });
            allocatorService=proxy(AllocatorService.class,(p,m,a)-> {
                assertEquals("releasePortsForInstanceUpdate",m.getName());releasedOwner=(Instance)a[0];
                for(Object port:List.class.cast(a[1]))released.add(Port.class.cast(port));return null;
            });
            eventService=proxy(EventService.class,(p,m,a)-> {assertEquals("publish",m.getName());invalidations++;return true;});
        }
        void run() {handle(proxy(ProcessState.class,(p,m,a)-> {assertEquals("getResource",m.getName());return child;}),null);}
        @Override protected ExitReason deactivateThenRemove(Object port,Map<String,Object> data) {
            Port value=(Port)port;removed.add(value);value.setRemoved(new Date());return null;
        }
    }
}
