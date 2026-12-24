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

import org.junit.jupiter.api.Test;
import org.openrewrite.DocumentExample;
import org.openrewrite.test.RecipeSpec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openrewrite.gradle.Assertions.buildGradle;
import static org.openrewrite.gradle.Assertions.settingsGradle;
import static org.openrewrite.gradle.toolingapi.Assertions.withToolingApi;
import static org.openrewrite.java.Assertions.mavenProject;
import static org.openrewrite.maven.Assertions.pomXml;
import static org.openrewrite.properties.Assertions.properties;

class UpdateMicronautSessionTest extends Micronaut4RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipeFromResources(
          "org.openrewrite.java.micronaut.UpdateMicronautPlatformBom",
          "org.openrewrite.java.micronaut.UpdateMicronautSession");
    }

    @DocumentExample
    @Test
    void updateGradleDependencies() {
        rewriteRun(
          spec -> spec.beforeRecipe(withToolingApi()),
          mavenProject("project",
            //language=groovy
            buildGradle(
              """
                plugins {
                    id "java-library"
                }
                dependencies {
                    implementation(platform("io.micronaut.platform:micronaut-platform:%s"))
                    implementation("io.micronaut:micronaut-session")
                }
                repositories {
                    mavenCentral()
                }
                """.formatted(latestMicronautVersion),
              """
                plugins {
                    id "java-library"
                }
                dependencies {
                    implementation(platform("io.micronaut.platform:micronaut-platform:%s"))
                    implementation("io.micronaut.session:micronaut-session")
                }
                repositories {
                    mavenCentral()
                }
                """.formatted(latestMicronautVersion)
            )
          )
        );
    }

    @Test
    void keepGradleDependencyVersionlessWhenMicronautPluginSuppliesPlatform() {
        rewriteRun(
          // Micronaut 3.7's Gradle plugin applies a Shadow plugin that Gradle 9 no longer supports
          spec -> spec.recipeFromResources(
              "org.openrewrite.java.micronaut.UpdateBuildToMicronaut4Version",
              "org.openrewrite.java.micronaut.UpdateBuildPlugins",
              "org.openrewrite.java.micronaut.UpdateMicronautSession")
            .beforeRecipe(withToolingApi("8.14.5")),
          properties(
            "micronautVersion=" + getLatestMN3Version(),
            "micronautVersion=" + latestMicronautVersion,
            s -> s.path("gradle.properties")
          ),
          settingsGradle("include 'app'"),
          //language=groovy
          buildGradle(
            """
              plugins {
                  id("io.micronaut.application") version "3.7.9"
              }
              repositories {
                  mavenCentral()
              }
              dependencies {
                  implementation("io.micronaut:micronaut-session")
              }
              """,
            """
              plugins {
                  id("io.micronaut.application") version "%s"
              }
              repositories {
                  mavenCentral()
              }
              dependencies {
                  implementation("io.micronaut.session:micronaut-session")
              }
              """.formatted(latestApplicationPluginVersion),
            s -> s.path("app/build.gradle")
          )
        );
    }

    @Test
    void addVersionToGradleDependencyWhenBuildDeclaresMicronaut3Bom() {
        rewriteRun(
          spec -> spec.recipeFromResources(
              "org.openrewrite.java.micronaut.UpdateBuildToMicronaut4Version",
              "org.openrewrite.java.micronaut.UpdateMicronautSession")
            .beforeRecipe(withToolingApi()),
          properties(
            "micronautVersion=" + getLatestMN3Version(),
            "micronautVersion=" + latestMicronautVersion,
            s -> s.path("gradle.properties")
          ),
          //language=groovy
          buildGradle(
            """
              plugins {
                  id "java-library"
              }
              repositories {
                  mavenCentral()
              }
              dependencies {
                  implementation(platform("io.micronaut:micronaut-bom:%s"))
                  implementation("io.micronaut:micronaut-session")
              }
              """.formatted(getLatestMN3Version()),
            spec -> spec.after(actual -> assertThat(actual)
              .containsPattern("implementation\\(\"io.micronaut.session:micronaut-session:4\\.\\d+\\.\\d+\"\\)")
              .actual())
          )
        );
    }

    @Test
    void updateMavenDependencies() {
        rewriteRun(
          mavenProject("project",
            //language=xml
            pomXml(
              """
                <project>
                    <groupId>com.mycompany.app</groupId>
                    <artifactId>my-app</artifactId>
                    <version>1</version>
                    <parent>
                        <groupId>io.micronaut</groupId>
                        <artifactId>micronaut-parent</artifactId>
                        <version>%s</version>
                    </parent>
                    <dependencies>
                        <dependency>
                            <groupId>io.micronaut</groupId>
                            <artifactId>micronaut-session</artifactId>
                        </dependency>
                    </dependencies>
                </project>
                """.formatted(getLatestMN3Version()),
              """
                <project>
                    <groupId>com.mycompany.app</groupId>
                    <artifactId>my-app</artifactId>
                    <version>1</version>
                    <parent>
                        <groupId>io.micronaut.platform</groupId>
                        <artifactId>micronaut-parent</artifactId>
                        <version>%s</version>
                    </parent>
                    <dependencies>
                        <dependency>
                            <groupId>io.micronaut.session</groupId>
                            <artifactId>micronaut-session</artifactId>
                        </dependency>
                    </dependencies>
                </project>
                """.formatted(latestMicronautVersion)
            )
          )
        );
    }

    @Test
    void updateGradleDependencyWithExplicitVersion() {
        rewriteRun(
          spec -> spec.beforeRecipe(withToolingApi()),
          mavenProject("project",
            //language=groovy
            buildGradle(
              """
                plugins {
                    id "java-library"
                }
                dependencies {
                    implementation("io.micronaut:micronaut-session:3.10.15")
                }
                repositories {
                    mavenCentral()
                }
                """,
              spec -> spec.after(actual -> assertThat(actual)
                .containsPattern("implementation\\(\"io.micronaut.session:micronaut-session:4\\.\\d+\\.\\d+\"\\)")
                .actual())
            )
          )
        );
    }

    @Test
    void updateMavenDependencyWithExplicitVersion() {
        rewriteRun(
          mavenProject("project",
            //language=xml
            pomXml(
              """
                <project>
                    <groupId>com.mycompany.app</groupId>
                    <artifactId>my-app</artifactId>
                    <version>1</version>
                    <dependencies>
                        <dependency>
                            <groupId>io.micronaut</groupId>
                            <artifactId>micronaut-session</artifactId>
                            <version>3.10.15</version>
                        </dependency>
                    </dependencies>
                </project>
                """,
              spec -> spec.after(actual -> assertThat(actual)
                .containsPattern("<groupId>io.micronaut.session</groupId>\\s*<artifactId>micronaut-session</artifactId>\\s*<version>4\\.\\d+\\.\\d+</version>")
                .actual())
            )
          )
        );
    }
}
