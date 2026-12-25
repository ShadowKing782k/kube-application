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
- Reports `status.ready` as true only once the Deployment has fully rolled out
- Records a Kubernetes event when the status changes, including failures
- Leaves the replica count to the HorizontalPodAutoscaler when it targets the Deployment

## Run locally

You need JDK 21 or later, a test cluster (for example kind or minikube) and `kubectl` pointing at it.

```bash
# Build and test, which also generates the CRD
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
kubectl get kubeapplication nginx1-kube-application -n devops -o jsonpath='{.status}'
```

CPU-based autoscaling also needs metrics-server in the cluster.

## Install with Helm

There is no public image yet, so build one and make it available to your cluster. For kind:

```bash
./mvnw package
docker build -t kube-application:1.0.0 .
kind load docker-image kube-application:1.0.0

helm install kube-application charts \
  --namespace kube-application --create-namespace \
  --set image.repository=kube-application
```

The chart also installs the CRD from `charts/crds`. After changing the Java spec classes, refresh it:

```bash
cp target/kubernetes/kubeapplications.phoenix.io-v1.yml charts/crds/
```

Helm does not upgrade CRDs, so apply a changed CRD with `kubectl apply -f charts/crds`.

## Custom resource

| Field | Contents |
| --- | --- |
| `spec.deploymentConfig` | Deployment metadata and spec |
| `spec.serviceConfig` | Service metadata and spec |
| `spec.hpaConfig` | HorizontalPodAutoscaler metadata and spec |

All three are required. Children are always created in the namespace of the `KubeApplication`.

See [the example](examples/nginx-kube-application.yaml) for a complete resource.

## Tests

```bash
./mvnw test
```

The tests run the reconciler against a mock API server, so they do not need a cluster.
