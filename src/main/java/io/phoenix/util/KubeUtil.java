package io.phoenix.util;

import io.fabric8.kubernetes.api.model.EventBuilder;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.OwnerReference;
import io.fabric8.kubernetes.api.model.OwnerReferenceBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.phoenix.KubeApplication;
import org.jboss.logging.Logger;

import java.time.Instant;

public class KubeUtil {
    private static final Logger log = Logger.getLogger(KubeUtil.class);

    static final String MANAGED_BY_KEY = "app.kubernetes.io/managed-by";
    static final String MANAGED_BY_VALUE = "kube-application-controller";
    static final String MANAGED_BY_RESOURCE = "phoenix.io/resource";
    public static final String MANAGED_BY_SELECTOR = MANAGED_BY_KEY + "=" + MANAGED_BY_VALUE;

    private KubeUtil() {
    }

    /** Metadata for a child resource: labelled, owned by the KubeApplication and in its namespace. */
    public static ObjectMeta childMetadata(ObjectMeta metadata, KubeApplication resource) {
        String namespace = resource.getMetadata().getNamespace();
        if (metadata.getNamespace() != null && !metadata.getNamespace().equals(namespace)) {
            // Kubernetes garbage-collects children whose owner is in another namespace
            throw new IllegalArgumentException("%s must be in namespace %s, not %s"
                    .formatted(metadata.getName(), namespace, metadata.getNamespace()));
        }
        return new ObjectMetaBuilder(metadata)
                .withNamespace(namespace)
                .addToLabels(MANAGED_BY_KEY, MANAGED_BY_VALUE)
                .addToLabels(MANAGED_BY_RESOURCE, resource.getMetadata().getName())
                .withOwnerReferences(ownerReference(resource))
                .build();
    }

    private static OwnerReference ownerReference(KubeApplication resource) {
        return new OwnerReferenceBuilder()
                .withApiVersion(resource.getApiVersion())
                .withKind(resource.getKind())
                .withName(resource.getMetadata().getName())
                .withUid(resource.getMetadata().getUid())
                .build();
    }

    /** Records a Kubernetes event. Events are informational, so a failure here is only logged. */
    public static void generateEvent(KubeApplication resource, KubernetesClient client, String message, String type, String reason) {
        String now = Instant.now().toString();
        var event = new EventBuilder()
                .withNewMetadata()
                .withGenerateName(resource.getMetadata().getName() + "-")
                .withNamespace(resource.getMetadata().getNamespace())
                .endMetadata()
                .withNewInvolvedObject()
                .withApiVersion(resource.getApiVersion())
                .withKind(resource.getKind())
                .withName(resource.getMetadata().getName())
                .withNamespace(resource.getMetadata().getNamespace())
                .withUid(resource.getMetadata().getUid())
                .endInvolvedObject()
                .withNewSource()
                .withComponent(MANAGED_BY_VALUE)
                .endSource()
                .withMessage(message)
                .withReason(reason)
                .withType(type)
                .withFirstTimestamp(now)
                .withLastTimestamp(now)
                .withCount(1)
                .build();
        try {
            client.resource(event).create();
        } catch (KubernetesClientException e) {
            log.warnf("Could not record event for %s: %s", resource.getMetadata().getName(), e.getMessage());
        }
    }
}
