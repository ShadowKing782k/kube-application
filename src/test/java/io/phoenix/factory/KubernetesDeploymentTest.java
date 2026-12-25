package io.phoenix.factory;

import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class KubernetesDeploymentTest {

    @Test
    void readyWhenEveryReplicaIsUpdatedAndAvailable() {
        assertTrue(KubernetesDeployment.isReady(deployment(2, 2, 2, 2, 2)));
    }

    @Test
    void notReadyWhileStatusDescribesAnOlderVersion() {
        assertFalse(KubernetesDeployment.isReady(deployment(1, 2, 2, 2, 2)));
    }

    @Test
    void notReadyWhileOldReplicasRemain() {
        assertFalse(KubernetesDeployment.isReady(deployment(2, 2, 3, 2, 2)));
    }

    @Test
    void notReadyWhileReplicasAreUnavailable() {
        assertFalse(KubernetesDeployment.isReady(deployment(2, 2, 2, 2, 1)));
    }

    @Test
    void notReadyWithoutStatus() {
        var deployment = deployment(2, 2, 2, 2, 2);
        deployment.setStatus(null);
        assertFalse(KubernetesDeployment.isReady(deployment));
    }

    private static Deployment deployment(long observed, int desired, int replicas, int updated, int available) {
        return new DeploymentBuilder()
                .withNewMetadata().withName("web").withGeneration(2L).endMetadata()
                .withNewSpec().withReplicas(desired).endSpec()
                .withNewStatus()
                .withObservedGeneration(observed)
                .withReplicas(replicas).withUpdatedReplicas(updated).withAvailableReplicas(available)
                .endStatus()
                .build();
    }
}
