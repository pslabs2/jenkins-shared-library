def call(Map config = [:]) {
    def frontendDir = config.frontendDir ?: 'frontend'
    def backendDir = config.backendDir ?: 'backend'
    def registry = config.registry ?: 'ghcr.io'
    def credentialsId = config.credentialsId ?: 'ghcr-publish'
    def images = config.images ?: [
        [image: 'ghcr.io/pslabs2/chat-jenkins-backend', context: backendDir],
        [image: 'ghcr.io/pslabs2/chat-jenkins-frontend', context: frontendDir]
    ]

    pipeline {
        agent {
            kubernetes {
                defaultContainer 'jnlp'
                yaml libraryResource('pods/ci.yaml')
            }
        }
        options {
            timestamps()
            timeout(time: 30, unit: 'MINUTES')
            disableConcurrentBuilds(abortPrevious: true)
            skipDefaultCheckout(true)
            buildDiscarder(logRotator(
                daysToKeepStr: '14',
                numToKeepStr: '10',
                artifactNumToKeepStr: '5'
            ))
        }
        environment {
            CI = 'true'
        }
        stages {
            stage('Checkout') {
                steps {
                    checkout scm
                }
            }
            stage('Continuous Integration') {
                parallel {
                    stage('Frontend') {
                        steps {
                            nodeCI(directory: frontendDir)
                        }
                    }
                    stage('Backend') {
                        steps {
                            pythonCI(directory: backendDir)
                        }
                    }
                }
            }
            stage('Publish container images') {
                agent {
                    kubernetes {
                        defaultContainer 'jnlp'
                        yaml libraryResource('pods/docker.yaml')
                    }
                }
                when {
                    beforeAgent true
                    anyOf {
                        branch 'main'
                        tag pattern: 'v*', comparator: 'GLOB'
                    }
                }
                steps {
                    script {
                        def scmVars = checkout scm
                        if (!scmVars.GIT_COMMIT) {
                            error('Unable to determine Git commit SHA')
                        }
                        env.GIT_COMMIT = scmVars.GIT_COMMIT
                        echo "Publishing commit: ${env.GIT_COMMIT}"
                        publishImages(registry: registry, credentialsId: credentialsId, images: images)
                    }
                }
            }
        }
        post {
            always {
                junit(testResults: '**/reports/junit.xml', allowEmptyResults: true)
            }
            success {
                archiveArtifacts(
                    artifacts: "${frontendDir}/dist/**,${backendDir}/dist/**",
                    fingerprint: true
                )
                echo 'CI completed successfully'
            }
            failure {
                echo 'CI failed. Check the pipeline logs.'
            }
        }
    }
}
