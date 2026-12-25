package io.phoenix.factory;

public interface KubernetesResource {
    /**
     * Applies the resource to the cluster without waiting for it to become ready.
     *
     * @return whether the resource is ready now
     */
    boolean apply();
}
