import java.nio.file.Files

class StepHarness {
    File root
    File currentDir
    File log
    Map<String, String> variables = [:]
    Map env = [:]
    List containers = []
    Binding binding = new Binding()

    StepHarness() {
        root = Files.createTempDirectory('jenkins-library-test-').toFile()
        currentDir = root
        log = new File(root, 'commands.log')
        def bin = new File(root, 'bin')
        bin.mkdir()
        ['npm', 'uv', 'docker'].each { name ->
            def executable = new File(bin, name)
            executable.text = '''#!/bin/sh
printf '%s\\n' "$(basename "$0") $*" >> "$COMMAND_LOG"
if [ "$(basename "$0")" = docker ] && [ "$1" = build ] && [ "${FAIL_BUILD:-}" = yes ]; then
    exit 1
fi
'''
            executable.setExecutable(true)
        }
        variables.putAll([
            PATH: "${bin.absolutePath}:${System.getenv('PATH')}".toString(),
            COMMAND_LOG: log.absolutePath,
            DOCKER_CONFIG: new File(root, 'docker-config').absolutePath
        ])
        binding.setVariable('env', env)
        binding.setVariable('container', { String name, Closure body ->
            containers << name
            body()
        })
        binding.setVariable('dir', { String name, Closure body ->
            def previous = currentDir
            currentDir = new File(root, name)
            currentDir.mkdirs()
            try {
                body()
            } finally {
                currentDir = previous
            }
        })
        binding.setVariable('withEnv', { List entries, Closure body ->
            def previous = new LinkedHashMap(variables)
            entries.each {
                def (key, value) = it.split('=', 2)
                variables[key] = value
            }
            try {
                body()
            } finally {
                variables.clear()
                variables.putAll(previous)
            }
        })
        binding.setVariable('usernamePassword', { Map args -> args })
        binding.setVariable('withCredentials', { List credentials, Closure body ->
            def previous = new LinkedHashMap(variables)
            variables[credentials[0].usernameVariable] = 'test-user'
            variables[credentials[0].passwordVariable] = 'dummy'
            try {
                body()
            } finally {
                variables.clear()
                variables.putAll(previous)
            }
        })
        binding.setVariable('sh', { arg -> shell(arg) })
        binding.setVariable('error', { String message -> throw new IllegalArgumentException(message) })
        binding.setVariable('echo', { String message -> })
        binding.setVariable('buildImage', { Map args -> run('buildImage', args) })
        binding.setVariable('pushImage', { Map args -> run('pushImage', args) })
    }

    def run(String name, Map args = [:]) {
        new GroovyShell(binding).parse(new File("vars/${name}.groovy")).call(args)
    }

    def shell(arg) {
        def script = arg instanceof Map ? arg.script : arg
        def processBuilder = new ProcessBuilder('sh', '-c', script.toString())
        processBuilder.directory(currentDir)
        processBuilder.environment().putAll(variables)
        processBuilder.redirectErrorStream(true)
        def process = processBuilder.start()
        def output = process.inputStream.text
        def status = process.waitFor()
        if (arg instanceof Map && arg.returnStatus) {
            return status
        }
        if (status != 0) {
            throw new IllegalStateException("Shell failed (${status}): ${output}")
        }
        return null
    }

    List<String> commands() {
        log.exists() ? log.readLines() : []
    }
}

def h = new StepHarness()
try {
    // Parse the declarative entry point as well as running the standalone steps.
    new GroovyShell().parse(new File('vars/chatJenkinsCI.groovy'))

    h.run('nodeCI', [directory: 'web', container: 'node'])
    assert h.containers == ['node']
    assert h.commands() == [
        'npm ci --cache .npm-cache',
        'npm run lint',
        'npm test -- --reporter=default --reporter=junit --outputFile=reports/junit.xml',
        'npm run build'
    ]
    assert new File(h.root, 'web/reports').directory

    h.log.text = ''
    h.run('pythonCI')
    assert h.containers.last() == 'backend'
    assert h.commands() == [
        'uv sync --locked',
        'uv run --no-sync ruff check .',
        'uv run --no-sync ruff format --check .',
        'uv run --no-sync pytest --junitxml=reports/junit.xml',
        'uv build --wheel'
    ]
    assert new File(h.root, 'backend/reports').directory

    h.log.text = ''
    h.env.putAll([GIT_COMMIT: '1234567890', BRANCH_NAME: 'main'])
    def config = [registry: 'ghcr.io', credentialsId: 'test-credential',
                  images: [[image: 'ghcr.io/example/api', context: 'api'],
                           [image: 'ghcr.io/example/web', context: 'web']]]
    h.run('publishImages', config)
    assert h.commands() == [
        'docker info',
        'docker login ghcr.io --username test-user --password-stdin',
        'docker build --pull --tag ghcr.io/example/api:sha-1234567 api',
        'docker push ghcr.io/example/api:sha-1234567',
        'docker tag ghcr.io/example/api:sha-1234567 ghcr.io/example/api:latest',
        'docker push ghcr.io/example/api:latest',
        'docker build --pull --tag ghcr.io/example/web:sha-1234567 web',
        'docker push ghcr.io/example/web:sha-1234567',
        'docker tag ghcr.io/example/web:sha-1234567 ghcr.io/example/web:latest',
        'docker push ghcr.io/example/web:latest',
        'docker logout ghcr.io'
    ]

    h.log.text = ''
    h.env.putAll([TAG_NAME: 'v1.2.3', BRANCH_NAME: 'v1.2.3'])
    h.run('publishImages', config)
    assert h.commands().contains('docker push ghcr.io/example/api:v1.2.3')
    assert !h.commands().any { it.contains(':latest') }
    assert h.commands().last() == 'docker logout ghcr.io'

    h.log.text = ''
    h.variables.FAIL_BUILD = 'yes'
    try {
        h.run('publishImages', config)
        assert false: 'Expected the build to fail'
    } catch (IllegalStateException expected) {
        assert h.commands().last() == 'docker logout ghcr.io'
        assert !h.commands().any { it.startsWith('docker push') }
    }

    h.variables.remove('FAIL_BUILD')
    h.log.text = ''
    h.run('buildImage', [image: 'ghcr.io/example/api', tag: 'test',
                         context: 'api; touch injected'])
    assert h.commands() == ['docker build --pull --tag ghcr.io/example/api:test api; touch injected']
    assert !new File(h.root, 'injected').exists()

    try {
        h.run('buildImage', [image: 'example', tag: 'tag'])
        assert false: 'Expected missing context to fail'
    } catch (IllegalArgumentException expected) {
        assert expected.message.contains('context')
    }
    h.env.clear()
    try {
        h.run('publishImages', config)
        assert false: 'Expected missing commit to fail'
    } catch (IllegalArgumentException expected) {
        assert expected.message.contains('commit')
    }
    println 'Shared step tests passed'
} finally {
    h.root.deleteDir()
}
