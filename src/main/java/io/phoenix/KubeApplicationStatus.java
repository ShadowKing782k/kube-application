package io.phoenix;

import java.util.Objects;

public class KubeApplicationStatus {
    private boolean ready;
    private String message;

    public KubeApplicationStatus() {
    }

    public KubeApplicationStatus(boolean ready, String message) {
        this.ready = ready;
        this.message = message;
    }

    public boolean isReady() {
        return ready;
    }

    public void setReady(boolean ready) {
        this.ready = ready;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof KubeApplicationStatus other
                && ready == other.ready
                && Objects.equals(message, other.message);
    }

    @Override
    public int hashCode() {
        return Objects.hash(ready, message);
    }
}
