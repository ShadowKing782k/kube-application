package io.phoenix;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.autoscaling.v2.HorizontalPodAutoscaler;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.javaoperatorsdk.operator.api.config.informer.InformerConfiguration;
import io.javaoperatorsdk.operator.api.reconciler.*;
import io.javaoperatorsdk.operator.processing.event.source.EventSource;
import io.javaoperatorsdk.operator.processing.event.source.informer.InformerEventSource;
import io.javaoperatorsdk.operator.processing.event.source.informer.Mappers;
import io.phoenix.factory.ResourceFactory;
import io.phoenix.util.KubeUtil;
import org.jboss.logging.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@ControllerConfiguration(finalizerName = "phoenix.io/finalizer")
@MaxReconciliationInterval(interval = 300L, timeUnit = TimeUnit.SECONDS)
public class KubeApplicationReconciler implements Reconciler<KubeApplication>,
        EventSourceInitializer<KubeApplication>, ErrorStatusHandler<KubeApplication> {

    private static final Logger log = Logger.getLogger(KubeApplicationReconciler.class);
    private static final List<String> RESOURCE_TYPES = List.of("deployment", "service", "hpa");

    private final KubernetesClient client;
    private final ResourceFactory factory = new ResourceFactory();

    public KubeApplicationReconciler(KubernetesClient client) {
        this.client = client;
    }

    /** Reconcile a KubeApplication whenever one of the resources it owns changes. */
    @Override
    public Map<String, EventSource> prepareEventSources(EventSourceContext<KubeApplication> context) {
        return EventSourceInitializer.nameEventSources(
                childEventSource(Deployment.class, context),
                childEventSource(Service.class, context),
                childEventSource(HorizontalPodAutoscaler.class, context));
    }

    private <R extends HasMetadata> EventSource childEventSource(Class<R> type, EventSourceContext<KubeApplication> context) {
        return new InformerEventSource<>(InformerConfiguration.from(type, context)
                .withLabelSelector(KubeUtil.MANAGED_BY_SELECTOR)
                .withSecondaryToPrimaryMapper(Mappers.fromOwnerType(KubeApplication.class))
                .build(), context);
    }

    @Override
    public UpdateControl<KubeApplication> reconcile(KubeApplication resource, Context<KubeApplication> context) {
        log.infof("Reconciling %s/%s", resource.getMetadata().getNamespace(), resource.getMetadata().getName());

        // Apply everything before reporting, so one slow resource does not hold back the others
        List<String> notReady = new ArrayList<>();
        for (String type : RESOURCE_TYPES) {
            if (!factory.getResource(type, client, resource).apply()) {
                notReady.add(type);
            }
        }

        var status = notReady.isEmpty()
                ? new KubeApplicationStatus(true, "All resources are ready")
                : new KubeApplicationStatus(false, "Waiting for: " + String.join(", ", notReady));
        if (status.equals(resource.getStatus())) {
            return UpdateControl.noUpdate();
        }
        resource.setStatus(status);
        KubeUtil.generateEvent(resource, client, status.getMessage(), "Normal",
                status.isReady() ? "Ready" : "Progressing");
        return UpdateControl.updateStatus(resource);
    }

    @Override
    public ErrorStatusUpdateControl<KubeApplication> updateErrorStatus(KubeApplication resource,
                                                                       Context<KubeApplication> context, Exception e) {
        var status = new KubeApplicationStatus(false, "Failed to apply resources: " + e.getMessage());
        if (status.equals(resource.getStatus())) {
            return ErrorStatusUpdateControl.noStatusUpdate();
        }
        resource.setStatus(status);
        KubeUtil.generateEvent(resource, client, status.getMessage(), "Warning", "ReconcileFailed");
        return ErrorStatusUpdateControl.updateStatus(resource);
    }
}
