package io.phoenix;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fabric8.kubernetes.api.model.Event;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder;
import io.fabric8.kubernetes.api.model.autoscaling.v2.HorizontalPodAutoscaler;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.server.mock.EnableKubernetesMockClient;
import io.fabric8.kubernetes.client.server.mock.KubernetesMockServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Runs the reconciler against canned API responses and checks the requests it sends. */
@EnableKubernetesMockClient
class KubeApplicationReconcilerTest {
    private static final String APPLY = "?fieldManager=fabric8&force=true";
    private static final String DEPLOYMENT = "/apis/apps/v1/namespaces/devops/deployments/nginx1-deployment" + APPLY;
    private static final String SERVICE = "/api/v1/namespaces/devops/services/nginx1-service" + APPLY;
    private static final String HPA = "/apis/autoscaling/v2/namespaces/devops/horizontalpodautoscalers/nginx1-hpa" + APPLY;
    private static final String EVENTS = "/api/v1/namespaces/devops/events";

    // Injected by the mock server extension
    KubernetesMockServer server;
    KubernetesClient client;

    private KubeApplicationReconciler reconciler;
    private KubeApplication app;

    record Sent(String method, String path, JsonNode body) {
    }

    @BeforeEach
    void setUp() throws IOException {
        reconciler = new KubeApplicationReconciler(client);
        try (var example = new FileInputStream("examples/nginx-kube-application.yaml")) {
            app = client.getKubernetesSerialization().unmarshal(example, KubeApplication.class);
        }
        app.getMetadata().setUid("test-uid");
        server.expect().patch().withPath(SERVICE).andReturn(200, new Service()).always();
        server.expect().patch().withPath(HPA).andReturn(200, new HorizontalPodAutoscaler()).always();
        server.expect().post().withPath(EVENTS).andReturn(201, new Event()).always();
    }

    @Test
    void appliesAllChildrenOwnedByTheApplication() throws Exception {
        replyWithAvailableReplicas(0);
        reconciler.reconcile(app, null);

        var applied = sent("PATCH");
        assertEquals(List.of(DEPLOYMENT, SERVICE, HPA), applied.stream().map(Sent::path).toList());
        for (var request : applied) {
            var metadata = request.body().get("metadata");
            assertEquals("test-uid", metadata.at("/ownerReferences/0/uid").asText());
            assertEquals("kube-application-controller", metadata.at("/labels/app.kubernetes.io~1managed-by").asText());
        }
    }

    @Test
    void reportsNotReadyWhileTheDeploymentIsUnavailable() {
        replyWithAvailableReplicas(0);
        var control = reconciler.reconcile(app, null);

        assertTrue(control.isUpdateStatus());
        assertFalse(app.getStatus().isReady());
        assertEquals("Waiting for: deployment", app.getStatus().getMessage());
    }

    @Test
    void reportsReadyOnceTheDeploymentIsAvailable() {
        app.setStatus(new KubeApplicationStatus(false, "Waiting for: deployment"));
        replyWithAvailableReplicas(1);
        var control = reconciler.reconcile(app, null);

        assertTrue(control.isUpdateStatus());
        assertTrue(app.getStatus().isReady());
    }

    @Test
    void doesNotRepeatStatusUpdatesOrEventsWhenNothingChanged() throws Exception {
        replyWithAvailableReplicas(0);
        reconciler.reconcile(app, null);
        var second = reconciler.reconcile(app, null);

        assertTrue(second.isNoUpdate());
        assertEquals(1, sent("POST").size());
    }

    @Test
    void leavesReplicasToTheAutoscaler() throws Exception {
        replyWithAvailableReplicas(0);
        app.getSpec().getDeploymentConfig().getSpec().setReplicas(3);
        reconciler.reconcile(app, null);

        assertFalse(sent("PATCH").get(0).body().get("spec").has("replicas"));
    }

    @Test
    void keepsReplicasWhenTheAutoscalerTargetsSomethingElse() throws Exception {
        replyWithAvailableReplicas(0);
        app.getSpec().getDeploymentConfig().getSpec().setReplicas(3);
        app.getSpec().getHpaConfig().getSpec().getScaleTargetRef().setName("another-deployment");
        reconciler.reconcile(app, null);

        assertEquals(3, sent("PATCH").get(0).body().at("/spec/replicas").asInt());
    }

    @Test
    void defaultsChildrenToTheApplicationNamespace() throws Exception {
        replyWithAvailableReplicas(0);
        app.getSpec().getDeploymentConfig().getMetadata().setNamespace(null);
        reconciler.reconcile(app, null);

        assertEquals("devops", sent("PATCH").get(0).body().at("/metadata/namespace").asText());
    }

    @Test
    void rejectsChildrenInAnotherNamespace() {
        replyWithAvailableReplicas(0);
        app.getSpec().getServiceConfig().getMetadata().setNamespace("elsewhere");

        var error = assertThrows(IllegalArgumentException.class, () -> reconciler.reconcile(app, null));
        assertEquals("nginx1-service must be in namespace devops, not elsewhere", error.getMessage());
    }

    @Test
    void doesNotHideApiFailures() {
        server.expect().patch().withPath(DEPLOYMENT).andReturn(403, null).always();
        assertThrows(RuntimeException.class, () -> reconciler.reconcile(app, null));
        assertNull(app.getStatus());
    }

    @Test
    void reportsFailuresInTheStatus() throws Exception {
        var control = reconciler.updateErrorStatus(app, null, new IllegalStateException("boom"));

        assertTrue(control.getResource().isPresent());
        assertFalse(app.getStatus().isReady());
        assertEquals("Failed to apply resources: boom", app.getStatus().getMessage());
        assertEquals("Warning", sent("POST").get(0).body().get("type").asText());
    }

    private void replyWithAvailableReplicas(int available) {
        Deployment reply = new DeploymentBuilder()
                .withNewMetadata().withName("nginx1-deployment").withGeneration(1L).endMetadata()
                .withNewSpec().withReplicas(1).endSpec()
                .withNewStatus().withObservedGeneration(1L)
                .withReplicas(1).withUpdatedReplicas(1).withAvailableReplicas(available).endStatus()
                .build();
        server.expect().patch().withPath(DEPLOYMENT).andReturn(200, reply).always();
    }

    /** All requests sent so far with the given method. */
    private List<Sent> sent(String method) throws Exception {
        var requests = new ArrayList<Sent>();
        for (int remaining = server.getRequestCount(); remaining > 0; remaining--) {
            var request = server.takeRequest(1, TimeUnit.SECONDS);
            if (request.getMethod().equals(method)) {
                requests.add(new Sent(method, request.getPath(), new ObjectMapper().readTree(request.getBody().readUtf8())));
            }
        }
        return requests;
    }
}
