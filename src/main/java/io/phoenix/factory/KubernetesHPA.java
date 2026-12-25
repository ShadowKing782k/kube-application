package io.phoenix.factory;

import io.fabric8.kubernetes.api.model.autoscaling.v2.HorizontalPodAutoscalerBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.phoenix.KubeApplication;

import static io.phoenix.util.KubeUtil.childMetadata;

public class KubernetesHPA implements KubernetesResource {
    private final KubernetesClient client;
    private final KubeApplication resource;

    public KubernetesHPA(KubeApplication resource, KubernetesClient client) {
        this.client = client;
        this.resource = resource;
    }

    @Override
    public boolean apply() {
        var config = resource.getSpec().getHpaConfig();
        var manifest = new HorizontalPodAutoscalerBuilder()
                .withMetadata(childMetadata(config.getMetadata(), resource))
                .withSpec(config.getSpec())
                .build();
        client.resource(manifest).forceConflicts().serverSideApply();
        return true; // An HPA has no rollout to wait for
    }
}
