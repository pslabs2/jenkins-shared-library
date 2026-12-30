def call(Map config) {
    if (!config.registry || !config.credentialsId || !config.images) {
        error('publishImages requires registry, credentialsId, and images')
    }
    if (!env.TAG_NAME && !env.GIT_COMMIT) {
        error('Unable to determine Git commit SHA')
    }
    def imageTag = env.TAG_NAME ?: "sha-${env.GIT_COMMIT.take(7)}"
    echo "Publishing image tag: ${imageTag}"

    container('docker') {
        withCredentials([usernamePassword(
            credentialsId: config.credentialsId,
            usernameVariable: 'REGISTRY_USERNAME',
            passwordVariable: 'REGISTRY_PASSWORD'
        )]) {
            withEnv(["REGISTRY=${config.registry}"]) {
                sh '''
                    set -eu
                    attempt=0
                    until docker info >/dev/null 2>&1; do
                        attempt=$((attempt + 1))
                        if [ "$attempt" -ge 30 ]; then
                            echo "Docker daemon did not become ready" >&2
                            exit 1
                        fi
                        sleep 2
                    done
                    mkdir -p "$DOCKER_CONFIG"
                    printf '%s' "$REGISTRY_PASSWORD" |
                        docker login "$REGISTRY" --username "$REGISTRY_USERNAME" --password-stdin
                '''
                try {
                    for (def image in config.images) {
                        buildImage(image: image.image, tag: imageTag, context: image.context)
                        pushImage(image: image.image, tag: imageTag, latest: env.BRANCH_NAME == 'main')
                    }
                } finally {
                    sh(script: 'docker logout "$REGISTRY" >/dev/null 2>&1', returnStatus: true)
                }
            }
        }
    }
}
