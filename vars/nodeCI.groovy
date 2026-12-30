def call(Map config = [:]) {
    container(config.container ?: 'frontend') {
        dir(config.directory ?: 'frontend') {
            sh '''
                npm ci --cache .npm-cache
                npm run lint

                mkdir -p reports
                npm test -- \
                    --reporter=default \
                    --reporter=junit \
                    --outputFile=reports/junit.xml

                npm run build
            '''
        }
    }
}
