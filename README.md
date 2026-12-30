# Jenkins shared library

Reusable Jenkins Pipeline steps extracted from
[`chat-jenkins`](https://github.com/pslabs2/chat-jenkins/blob/2b723b557d1faf6fe6c3a44c16c3cc5fd3976887/Jenkinsfile).

## Repository layout

| Path | Purpose |
| --- | --- |
| `vars/` | Jenkins shared-library steps callable from Pipelines. |
| `resources/pods/` | Kubernetes Pod templates loaded by shared-library steps. |
| `tests/` | Groovy tests with a mocked Jenkins environment. |
| `README.md` | Setup, usage, layout, and test documentation. |
| `LICENSE` | MIT license terms. |
| `vars/chatJenkinsCI.groovy` | Main declarative Pipeline for checkout, parallel CI, and publishing. |
| `vars/nodeCI.groovy` | Runs npm install, lint, JUnit tests, and build in the frontend container. |
| `vars/pythonCI.groovy` | Runs uv/ruff/pytest checks and builds the Python wheel. |
| `vars/publishImages.groovy` | Starts Docker, logs into the registry, and publishes configured images. |
| `vars/buildImage.groovy` | Builds one Docker image from a context with `--pull`. |
| `vars/pushImage.groovy` | Pushes an image tag and optionally pushes `latest`. |
| `resources/pods/ci.yaml` | Frontend and backend containers for CI jobs. |
| `resources/pods/docker.yaml` | Docker CLI and loopback Docker-in-Docker containers for publishing. |
| `tests/stepsTest.groovy` | Unit-style tests for the Node, Python, and image shared steps. |

## Setup

Configure this repository as a Jenkins shared library named `jenkins-shared-library`.
The pipeline requires the Kubernetes, Pipeline, Credentials Binding, Git and
JUnit plugins, a Kubernetes cloud capable of running the supplied pod templates,
and a Jenkins multibranch Pipeline job. The publishing pod uses privileged
Docker-in-Docker; the cluster must permit it. The unauthenticated daemon listens
only on the pod's loopback interface. Configure a username/password credential
named `ghcr-publish` with permission to push the images.

The chat-jenkins repository can then use this Jenkinsfile:

```groovy
@Library('jenkins-shared-library') _

chatJenkinsCI()
```

`chatJenkinsCI` checks out the source, runs Node and Python checks in parallel,
and publishes both images on `main` and `v*` tags. It uses a tag named after
the Git tag or `sha-` followed by the first seven commit characters; builds on
`main` additionally publish `latest`. Test reports are published on every
result, and frontend and backend build artifacts are archived on success.

Defaults match chat-jenkins. To reuse the pipeline with other paths or images:

```groovy
chatJenkinsCI(
    frontendDir: 'web',
    backendDir: 'api',
    registry: 'ghcr.io',
    credentialsId: 'ghcr-publish',
    images: [
        [image: 'ghcr.io/example/api', context: 'api'],
        [image: 'ghcr.io/example/web', context: 'web']
    ]
)
```

Image names must include the registry hostname. The registry credential must
authorize pushes to every configured image. The default pod uses containers
named `frontend` and `backend` and expects npm and uv project lockfiles.

## Individual steps

`nodeCI(directory: 'frontend', container: 'frontend')` runs npm install, lint,
JUnit tests and build. `pythonCI(directory: 'backend', container: 'backend')`
runs the corresponding uv, Ruff, pytest and wheel build commands. Each step
writes `reports/junit.xml` under its project directory.

Inside a container with a working Docker daemon, `buildImage(image: '...',
tag: '...', context: '...')` builds an image with `--pull`, and
`pushImage(image: '...', tag: '...', latest: true)` pushes it and optionally
tags and pushes `latest`. Authentication is the caller's responsibility when
using these steps independently. `publishImages` handles daemon readiness,
registry authentication and cleanup for the full pipeline.

The source pipeline has no Trivy scan or Helm deployment; this library does not
add either operation. The supplied publishing pod deliberately retains the
source's Docker-in-Docker setup rather than requiring BuildKit.

## Tests

With Groovy installed, run `groovy tests/stepsTest.groovy` from the repository
root. These tests exercise the shared steps with mocked Jenkins steps; a Jenkins
installation is still needed to validate the declarative pipeline and pods.
