def call(Map config = [:]) {
    container(config.container ?: 'backend') {
        dir(config.directory ?: 'backend') {
            sh '''
                export UV_CACHE_DIR="$PWD/.uv-cache"
                export UV_LINK_MODE=copy

                uv sync --locked
                uv run --no-sync ruff check .
                uv run --no-sync ruff format --check .

                mkdir -p reports
                uv run --no-sync pytest \
                    --junitxml=reports/junit.xml

                uv build --wheel
            '''
        }
    }
}
