pipeline {
    agent any

    options {
        timestamps()
        buildDiscarder(logRotator(numToKeepStr: '30'))
        parallelsAlwaysFailFast()
    }

    parameters {
        choice(name: 'TARGET', choices: ['local', 'grid', 'browserstack', 'saucelabs', 'lambdatest'], description: 'Execution target')
        choice(name: 'BROWSER', choices: ['chrome', 'firefox', 'edge'], description: 'Local browser')
    }

    environment {
        MAVEN_OPTS = '-Xmx1024m'
    }

    stages {
        stage('Checkout') {
            steps { checkout scm }
        }

        stage('API tests') {
            steps {
                sh 'mvn -B test -P api'
            }
        }

        stage('UI tests') {
            matrix {
                axes {
                    axis {
                        name 'BROWSER'
                        values 'chrome', 'firefox'
                    }
                }
                stages {
                    stage('Run') {
                        steps {
                            script {
                                def target = params.TARGET == 'grid' ? '-P grid -Dheadless=true' : "-P local -Dbrowser=${BROWSER} -Dheadless=true"
                                if (params.TARGET == 'browserstack') {
                                    withCredentials([usernamePassword(credentialsId: 'browserstack',
                                            usernameVariable: 'BROWSERSTACK_USERNAME',
                                            passwordVariable: 'BROWSERSTACK_ACCESS_KEY')]) {
                                        sh 'mvn -B test -P browserstack'
                                    }
                                } else {
                                    sh "mvn -B test ${target}"
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    post {
        always {
            allure([
                    includeProperties: false,
                    jdk: '',
                    results: [[pattern: 'target/allure-results/**']]
            ])
            archiveArtifacts artifacts: 'screenshots/**', allowEmptyArchive: true
        }
    }
}
