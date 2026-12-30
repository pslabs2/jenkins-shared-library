def call(Map config) {
    if (!config.image || !config.tag) {
        error('pushImage requires image and tag')
    }
    withEnv(["IMAGE_NAME=${config.image}", "IMAGE_TAG=${config.tag}"]) {
        sh '''
            set -eu
            docker push "$IMAGE_NAME:$IMAGE_TAG"
        '''
        if (config.latest) {
            sh '''
                set -eu
                docker tag "$IMAGE_NAME:$IMAGE_TAG" "$IMAGE_NAME:latest"
                docker push "$IMAGE_NAME:latest"
            '''
        }
    }
}
