package com.klu.api_gateway;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.DefaultRequest;
import org.springframework.cloud.client.loadbalancer.DefaultRequestContext;
import org.springframework.cloud.client.loadbalancer.Response;
import org.springframework.cloud.loadbalancer.core.RoundRobinLoadBalancer;
import org.springframework.cloud.loadbalancer.core.ServiceInstanceListSupplier;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.cloud.gateway.handler.predicate.PathRoutePredicateFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.boot.webflux.autoconfigure.WebFluxProperties;
import org.springframework.web.util.pattern.PathPatternParser;

import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;

class LoadBalancerTests {
    @Test
    void routesMicroservicesThroughEurekaServiceIds() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            PathRoutePredicateFactory pathFactory = new PathRoutePredicateFactory(new WebFluxProperties());
            pathFactory.setPathPatternParser(new PathPatternParser());
            context.getBeanFactory().registerSingleton("pathRoutePredicateFactory", pathFactory);
            context.refresh();
            RouteLocator routes = new GatewayRoutes().routes(new RouteLocatorBuilder(context));

            List<Route> configuredRoutes = routes.getRoutes().collectList().block();

            assertThat(configuredRoutes).isNotNull();
            assertThat(configuredRoutes)
                    .extracting(route -> route.getUri().toString())
                    .contains(
                            "lb://auth-service",
                            "lb://job-service",
                            "lb://application-service",
                            "lb://recruitement-service");
        }
    }

    @Test
    void roundRobinsAcrossHealthyInstancesOfTheEurekaService() {
        ServiceInstance first = instance("application-service:8083", 8083);
        ServiceInstance second = instance("application-service:8086", 8086);
        RoundRobinLoadBalancer loadBalancer = loadBalancer(List.of(first, second));

        List<ServiceInstance> selected = List.of(
                choose(loadBalancer),
                choose(loadBalancer),
                choose(loadBalancer),
                choose(loadBalancer));

        assertThat(selected).contains(first, second);
        assertThat(selected.stream().filter(instance -> instance.getPort() == 8083).count()).isEqualTo(2);
        assertThat(selected.stream().filter(instance -> instance.getPort() == 8086).count()).isEqualTo(2);
    }

    @Test
    void continuesUsingTheRemainingInstanceAndReturnsNoServerWhenAllAreUnavailable() {
        ServiceInstance remaining = instance("application-service:8086", 8086);
        RoundRobinLoadBalancer withOneHealthyInstance = loadBalancer(List.of(remaining));
        assertThat(choose(withOneHealthyInstance)).isEqualTo(remaining);

        Response<ServiceInstance> noServer = loadBalancer(List.of())
                .choose(new DefaultRequest<>(new DefaultRequestContext()))
                .block();
        assertThat(noServer).isNotNull();
        assertThat(noServer.hasServer()).isFalse();
    }

    private RoundRobinLoadBalancer loadBalancer(List<ServiceInstance> instances) {
        ServiceInstanceListSupplier supplier = new ServiceInstanceListSupplier() {
            @Override
            public String getServiceId() {
                return "application-service";
            }

            @Override
            public Flux<List<ServiceInstance>> get() {
                return Flux.just(instances);
            }
        };
        StaticListableBeanFactory factory = new StaticListableBeanFactory();
        factory.addBean("applicationServiceInstances", supplier);
        return new RoundRobinLoadBalancer(
                factory.getBeanProvider(ServiceInstanceListSupplier.class),
                "application-service");
    }

    private ServiceInstance choose(RoundRobinLoadBalancer loadBalancer) {
        Response<ServiceInstance> response = loadBalancer
                .choose(new DefaultRequest<>(new DefaultRequestContext()))
                .block();
        assertThat(response).isNotNull();
        assertThat(response.hasServer()).isTrue();
        return response.getServer();
    }

    private ServiceInstance instance(String instanceId, int port) {
        return new DefaultServiceInstance(
                instanceId,
                "application-service",
                "127.0.0.1",
                port,
                false);
    }
}
