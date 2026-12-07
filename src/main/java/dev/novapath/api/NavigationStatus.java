package dev.novapath.api;

import dev.novapath.core.Goal;
import dev.novapath.core.Path;

import java.util.Optional;

public record NavigationStatus(String process, boolean paused, boolean active, int nextNode,
                               Optional<Goal> goal, Optional<Path> path, Optional<String> failure) {
}
