package io.cattle.platform.servicediscovery.process;

import io.cattle.platform.allocator.service.AllocatorService;
import io.cattle.platform.core.constants.CommonStatesConstants;
import io.cattle.platform.core.constants.InstanceConstants;
import io.cattle.platform.core.constants.ServiceConstants;
import io.cattle.platform.core.model.Instance;
import io.cattle.platform.core.model.Port;
import io.cattle.platform.core.model.Service;
import io.cattle.platform.core.model.ServiceExposeMap;
import io.cattle.platform.core.util.PortSpec;
import io.cattle.platform.engine.handler.HandlerResult;
import io.cattle.platform.engine.handler.ProcessPreListener;
import io.cattle.platform.engine.process.ProcessInstance;
import io.cattle.platform.engine.process.ProcessState;
import io.cattle.platform.eventing.EventService;
import io.cattle.platform.eventing.model.EventVO;
import io.cattle.platform.iaas.event.IaasEvents;
import io.cattle.platform.object.util.DataAccessor;
import io.cattle.platform.process.common.handler.AbstractObjectProcessLogic;
import io.cattle.platform.servicediscovery.api.dao.ServiceExposeMapDao;
import io.cattle.platform.servicediscovery.api.util.ServiceDiscoveryUtil;
import io.cattle.platform.util.type.Priority;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.inject.Inject;
import jakarta.inject.Named;

/** Repair only the old LB listener-to-sidekick port copy before reservation. */
@Named
public class LoadBalancerSidekickPortCleanup extends AbstractObjectProcessLogic
        implements ProcessPreListener, Priority {
    @Inject ServiceExposeMapDao expMapDao;
    @Inject AllocatorService allocatorService;
    @Inject EventService eventService;

    @Override
    public HandlerResult handle(ProcessState state, ProcessInstance process) {
        Instance instance = (Instance) state.getResource();
        if (instance.getNetworkContainerId() == null) {
            return null;
        }
        ServiceExposeMap childMap = expMapDao.findInstanceExposeMap(instance);
        if (!managed(childMap)) {
            return null;
        }
        Service service = objectManager.loadResource(Service.class, childMap.getServiceId());
        if (service == null || service.getRemoved() != null ||
                !ServiceConstants.KIND_LOAD_BALANCER_SERVICE.equals(service.getKind()) ||
                !service.getAccountId().equals(instance.getAccountId())) {
            return null;
        }
        Instance parent = objectManager.loadResource(Instance.class, instance.getNetworkContainerId());
        if (parent == null || parent.getRemoved() != null ||
                !InstanceConstants.STATE_RUNNING.equals(parent.getState()) ||
                !service.getAccountId().equals(parent.getAccountId()) ||
                instance.getDeploymentUnitUuid() == null ||
                !instance.getDeploymentUnitUuid().equals(parent.getDeploymentUnitUuid()) ||
                !LoadBalancerServiceUpdatePostListener.isPrimaryLaunchConfig(parent) ||
                !managed(expMapDao.getServiceInstanceMap(service, parent))) {
            return null;
        }
        Map<String, Object> config = matchingSidekickConfig(service, instance);
        if (config == null) {
            return null; // Never guess from a different launch-config version.
        }
        List<Port> ports = objectManager.children(instance, Port.class);
        List<Port> stale = staleInheritedPorts(ports, objectManager.children(parent, Port.class),
                LoadBalancerServiceUpdatePostListener.portDefinitions(config.get(InstanceConstants.FIELD_PORTS)));
        if (stale.isEmpty()) {
            return null;
        }
        for (Port port : stale) {
            deactivateThenRemove(port, new HashMap<String, Object>());
        }
        // Release only this sidekick's old ownership, never the parent's ports.
        allocatorService.releasePortsForInstanceUpdate(instance, stale);
        List<String> retained = new ArrayList<>();
        for (Port port : ports) {
            if (!stale.contains(port) && port.getRemoved() == null) {
                retained.add(new PortSpec(port).toSpec());
            }
        }
        objectManager.setFields(instance, InstanceConstants.FIELD_PORTS, retained);
        eventService.publish(EventVO.newEvent(IaasEvents.INVALIDATE_INSTANCE_DATA_CACHE)
                .withResourceType(instance.getKind()).withResourceId(instance.getId().toString()));
        return null;
    }

    static boolean managed(ServiceExposeMap map) {
        return map != null && map.getRemoved() == null && Boolean.TRUE.equals(map.getManaged());
    }

    static Map<String, Object> matchingSidekickConfig(Service service, Instance instance) {
        Object name = DataAccessor.fieldMap(instance, InstanceConstants.FIELD_LABELS)
                .get(ServiceConstants.LABEL_SERVICE_LAUNCH_CONFIG);
        String version = DataAccessor.fieldString(instance, ServiceConstants.FIELD_VERSION);
        if (!(name instanceof String) || ServiceConstants.PRIMARY_LAUNCH_CONFIG_NAME.equals(name) || version == null) {
            return null;
        }
        Map<String, Object> config = ServiceDiscoveryUtil.getLaunchConfigDataAsMap(service, (String) name);
        return version.equals(config.get(ServiceConstants.FIELD_VERSION)) ? config : null;
    }

    static List<Port> staleInheritedPorts(List<Port> child, List<Port> parent, List<String> declared) {
        Set<String> ownerPorts = new HashSet<>();
        Set<String> ownPorts = new HashSet<>();
        for (Port port : parent) {
            if (port.getRemoved() == null && CommonStatesConstants.ACTIVE.equals(port.getState())) {
                ownerPorts.add(portIdentity(new PortSpec(port)));
            }
        }
        for (String definition : declared) {
            ownPorts.add(portIdentity(new PortSpec(definition)));
        }
        List<Port> stale = new ArrayList<>();
        for (Port port : child) {
            String spec = portIdentity(new PortSpec(port));
            if (port.getRemoved() == null && port.getPublicPort() != null &&
                    ownerPorts.contains(spec) && !ownPorts.contains(spec)) {
                stale.add(port);
            }
        }
        return stale;
    }

    static String portIdentity(PortSpec spec) {
        // The scheduler materializes the default IPv4 binding as 0.0.0.0;
        // old unreserved copies may still have null. Match those defaults only,
        // retaining specific IPv4/IPv6 addresses and distinct protocols.
        if (spec.getIpAddress() == null || spec.getIpAddress().isEmpty() ||
                "0.0.0.0".equals(spec.getIpAddress())) {
            spec.setIpAddress(null);
        }
        if (spec.getProtocol() == null || spec.getProtocol().isEmpty()) {
            spec.setProtocol("tcp");
        }
        return spec.toSpec();
    }

    @Override public String[] getProcessNames() { return new String[] {InstanceConstants.PROCESS_START}; }
    @Override public int getPriority() { return Priority.DEFAULT; }
}
