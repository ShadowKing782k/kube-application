package io.phoenix.factory;

import io.fabric8.kubernetes.api.model.ServiceBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.phoenix.KubeApplication;

import static io.phoenix.util.KubeUtil.childMetadata;

public class KubernetesService implements KubernetesResource {
    private final KubernetesClient client;
    private final KubeApplication resource;

    public KubernetesService(KubeApplication resource, KubernetesClient client) {
        this.client = client;
        this.resource = resource;
    }

    @Override
    public boolean apply() {
        var config = resource.getSpec().getServiceConfig();
        var manifest = new ServiceBuilder()
                .withMetadata(childMetadata(config.getMetadata(), resource))
                .withSpec(config.getSpec())
                .build();
        client.resource(manifest).forceConflicts().serverSideApply();
        return true; // A Service has no rollout to wait for
    }
}
