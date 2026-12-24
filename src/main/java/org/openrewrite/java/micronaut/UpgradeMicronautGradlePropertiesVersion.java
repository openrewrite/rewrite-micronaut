/*
 * Copyright 2023 the original author or authors.
 * <p>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * https://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.openrewrite.java.micronaut;

import lombok.EqualsAndHashCode;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.gradle.marker.GradleProject;
import org.openrewrite.marker.Markup;
import org.openrewrite.maven.MavenDownloadingException;
import org.openrewrite.maven.tree.GroupArtifactVersion;
import org.openrewrite.properties.PropertiesVisitor;
import org.openrewrite.properties.tree.Properties;
import org.openrewrite.semver.Semver;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

@EqualsAndHashCode(callSuper = false)
@Value
public class UpgradeMicronautGradlePropertiesVersion extends ScanningRecipe<Map<Path, UpgradeMicronautGradlePropertiesVersion.Upgrade>> {

    private static final String PROPERTY_KEY = "micronautVersion";
    private static final String FILE_MATCHER = "**/gradle.properties";

    @Option(displayName = "New version",
            description = "An exact version number, or node-style semver selector used to select the version number.",
            example = "4.x")
    String newVersion;

    @Override
    public Validated validate() {
        Validated validated = super.validate();
        //noinspection ConstantConditions
        if (newVersion != null) {
            validated = validated.and(Semver.validate(newVersion, null));
        }
        return validated;
    }

    String displayName = "Upgrade gradle.properties Micronaut version";

    String description = "Set the gradle.properties version number according to a node-style semver selector or to a specific version number.";

    @Value
    public static class Upgrade {
        String from;
        String to;
    }

    @Override
    public Map<Path, Upgrade> getInitialValue(ExecutionContext ctx) {
        return new HashMap<>();
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Map<Path, Upgrade> upgrades) {
        return Preconditions.check(new FindSourceFiles(FILE_MATCHER), new PropertiesVisitor<ExecutionContext>() {
            @Override
            public Properties visitEntry(Properties.Entry entry, ExecutionContext ctx) {
                if (PROPERTY_KEY.equals(entry.getKey())) {
                    String currentVersion = entry.getValue().getText();
                    try {
                        MicronautVersionHelper.getNewerVersion(newVersion, currentVersion, ctx).ifPresent(latestVersion ->
                                upgrades.put(directoryOf(getCursor().firstEnclosingOrThrow(Properties.File.class)),
                                        new Upgrade(currentVersion, latestVersion)));
                    } catch (MavenDownloadingException ignored) {
                        // The edit looks the version up again, and warns on the entry
                    }
                }
                return entry;
            }
        });
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Map<Path, Upgrade> upgrades) {
        TreeVisitor<?, ExecutionContext> changeProperty =
                Preconditions.check(new FindSourceFiles(FILE_MATCHER), new ChangePropertyValueVisitor(newVersion));
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof Properties.File) {
                    return changeProperty.visit(tree, ctx);
                }
                if (tree instanceof SourceFile) {
                    GradleProject project = tree.getMarkers().findFirst(GradleProject.class).orElse(null);
                    Upgrade upgrade = project == null ? null : upgradeFor((SourceFile) tree, upgrades);
                    if (upgrade != null) {
                        GradleProject updated = upgradePluginPlatform(project, upgrade, ctx);
                        if (updated != project) {
                            return tree.withMarkers(tree.getMarkers().setByType(updated));
                        }
                    }
                }
                return tree;
            }
        };
    }

    private static Path directoryOf(SourceFile file) {
        Path parent = file.getSourcePath().getParent();
        return parent == null ? Paths.get("") : parent;
    }

    /**
     * The upgrade of the property that a build file's project sees. A Gradle project inherits its parents' properties.
     */
    private static @Nullable Upgrade upgradeFor(SourceFile buildFile, Map<Path, Upgrade> upgrades) {
        for (Path directory = directoryOf(buildFile); directory != null; directory = directory.getParent()) {
            Upgrade upgrade = upgrades.get(directory);
            if (upgrade != null) {
                return upgrade;
            }
        }
        return upgrades.get(Paths.get(""));
    }

    /**
     * Micronaut's Gradle plugins add a platform of the property's version that no build file declares.
     */
    private static GradleProject upgradePluginPlatform(GradleProject project, Upgrade upgrade, ExecutionContext ctx) {
        if (project.getPlugins().stream().noneMatch(p -> p.getFullyQualifiedClassName().startsWith("io.micronaut.gradle."))) {
            return project;
        }
        GroupArtifactVersion to = Integer.parseInt(Semver.majorVersion(upgrade.getTo())) < 4 ?
                new GroupArtifactVersion("io.micronaut", "micronaut-bom", upgrade.getTo()) :
                new GroupArtifactVersion("io.micronaut.platform", "micronaut-platform", upgrade.getTo());
        return project.mapConfigurations(configuration -> configuration.mapDependencies(
                requested -> isMicronautPlatform(requested.getGav()) && upgrade.getFrom().equals(requested.getVersion()) ?
                        requested.withGav(to) : requested,
                project.getMavenRepositories(), ctx), ctx);
    }

    private static boolean isMicronautPlatform(GroupArtifactVersion gav) {
        return "io.micronaut".equals(gav.getGroupId()) && "micronaut-bom".equals(gav.getArtifactId()) ||
               "io.micronaut.platform".equals(gav.getGroupId()) && "micronaut-platform".equals(gav.getArtifactId());
    }

    @RequiredArgsConstructor
    private static class ChangePropertyValueVisitor extends PropertiesVisitor<ExecutionContext> {

        private final String newVersion;

        @Override
        public Properties visitEntry(Properties.Entry entry, ExecutionContext ctx) {
            if (PROPERTY_KEY.equals(entry.getKey())) {
                String currentVersion = entry.getValue().getText();
                String latestVersion;
                try {
                    latestVersion = MicronautVersionHelper.getNewerVersion(newVersion, currentVersion, ctx).orElse(null);
                } catch (MavenDownloadingException e) {
                    return Markup.warn(entry, e);
                }
                if (latestVersion != null && !currentVersion.equals(latestVersion)) {
                    entry = entry.withValue(entry.getValue().withText(latestVersion));
                }
            }
            return super.visitEntry(entry, ctx);
        }
    }
}
