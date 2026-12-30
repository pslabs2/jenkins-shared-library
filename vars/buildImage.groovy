def call(Map config) {
    if (!config.image || !config.tag || !config.context) {
        error('buildImage requires image, tag, and context')
    }
    withEnv([
        "IMAGE_NAME=${config.image}",
        "IMAGE_TAG=${config.tag}",
        "BUILD_CONTEXT=${config.context}"
    ]) {
        sh '''
            set -eu
            docker build --pull --tag "$IMAGE_NAME:$IMAGE_TAG" "$BUILD_CONTEXT"
        '''
    }
}
