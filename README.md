# kube-application

A Kubernetes operator, built with Java 21 and Quarkus, that manages an application's Deployment, Service and HorizontalPodAutoscaler through a single `KubeApplication` custom resource.

## How it works

```
KubeApplication  -->  operator  -->  Deployment
                                -->  Service
                                -->  HorizontalPodAutoscaler
```

- Applies each child resource with server-side apply
- Sets owner references, so deleting a `KubeApplication` removes its children
- Watches the child resources and reconciles when they change
- Reconciles again at least every 5 minutes
- Records Kubernetes events while waiting for resources to become ready

## Run locally

You need JDK 21, a test cluster (for example kind or minikube) and `kubectl` pointing at it.

```bash
# Build, which also generates the CRD
./mvnw package

# Install the CRD
kubectl apply -f target/kubernetes/kubeapplications.phoenix.io-v1.yml

# Start the operator
./mvnw quarkus:dev
```

## Try the example

In a second terminal:

```bash
kubectl create namespace devops
kubectl apply -f examples/nginx-kube-application.yaml
kubectl get deployments,services,hpa -n devops
```

CPU-based autoscaling also needs metrics-server and CPU requests on the containers.

## Custom resource

| Field | Contents |
| --- | --- |
| `spec.deploymentConfig` | Deployment metadata and spec |
| `spec.serviceConfig` | Service metadata and spec |
| `spec.hpaConfig` | HorizontalPodAutoscaler metadata and spec |

See [the example](examples/nginx-kube-application.yaml) for a complete resource.

## Roadmap

- Add unit and integration tests
- Report status only after all child resources are ready
- Finish the Helm chart in `charts/` (not ready for use yet)
