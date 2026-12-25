package io.phoenix.factory;

import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.phoenix.KubeApplication;

import static io.phoenix.util.KubeUtil.childMetadata;

public class KubernetesDeployment implements KubernetesResource {
    private final KubernetesClient client;
    private final KubeApplication resource;

    public KubernetesDeployment(KubeApplication resource, KubernetesClient client) {
        this.client = client;
        this.resource = resource;
    }

    @Override
    public boolean apply() {
        var config = resource.getSpec().getDeploymentConfig();
        var manifest = new DeploymentBuilder()
                .withMetadata(childMetadata(config.getMetadata(), resource))
                .withSpec(config.getSpec())
                .build();
        if (isScaledByHpa(manifest)) {
            // The autoscaler owns the replica count; setting it here would undo its scaling
            manifest = new DeploymentBuilder(manifest).editSpec().withReplicas(null).endSpec().build();
        }
        return isReady(client.resource(manifest).forceConflicts().serverSideApply());
    }

    private boolean isScaledByHpa(Deployment manifest) {
        var target = resource.getSpec().getHpaConfig().getSpec().getScaleTargetRef();
        return "Deployment".equals(target.getKind())
                && manifest.getMetadata().getName().equals(target.getName());
    }

    /** Ready once the latest version has been rolled out to every replica. */
    static boolean isReady(Deployment deployment) {
        var status = deployment.getStatus();
        if (status == null || status.getObservedGeneration() == null
                || status.getObservedGeneration() < deployment.getMetadata().getGeneration()) {
            return false;
        }
        int desired = deployment.getSpec().getReplicas();
        return orZero(status.getReplicas()) == desired
                && orZero(status.getUpdatedReplicas()) == desired
                && orZero(status.getAvailableReplicas()) == desired;
    }

    private static int orZero(Integer value) {
        return value == null ? 0 : value;
    }
}
