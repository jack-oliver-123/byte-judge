package com.jack.bytejudge.contest.contest.infrastructure.client;

import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;

import java.net.URI;

/** Resolves a peer through discovery, or uses an explicit URI in isolated tests. */
public final class ServiceUriResolver {
    private final LoadBalancerClient loadBalancer;
    private final String serviceId;
    private final URI override;

    public ServiceUriResolver(LoadBalancerClient loadBalancer, String serviceId, URI override) {
        this.loadBalancer = loadBalancer;
        this.serviceId = serviceId;
        this.override = override;
    }

    public URI resolve(String path) {
        if (override != null) {
            return override.resolve(path);
        }
        ServiceInstance instance = loadBalancer == null ? null : loadBalancer.choose(serviceId);
        if (instance == null) {
            throw new IllegalStateException("No " + serviceId + " instance is available.");
        }
        return instance.getUri().resolve(path);
    }
}
