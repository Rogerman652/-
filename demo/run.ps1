[CmdletBinding()]
param(
    [ValidateRange(1024,65535)][int]$Port,
    [string]$DataDir,
    [switch]$OpenBrowser,
    [switch]$Test
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$backend = Join-Path $root 'backend'
$frontend = Join-Path $root 'frontend'
$repository = Join-Path $HOME '.m2\repository'
$utf8 = New-Object System.Text.UTF8Encoding($false)

function Find-DemoJdk {
    $candidates = @($env:JAVA_HOME, 'D:\softeware\PyCharm 2025.3\jbr')
    $installed = Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($installed) { $candidates += Split-Path -Parent (Split-Path -Parent $installed.Source) }
    foreach ($homePath in $candidates) {
        if (!$homePath) { continue }
        $release = Join-Path $homePath 'release'
        $bin = Join-Path $homePath 'bin'
        if ((Test-Path -LiteralPath $release) -and
            (Test-Path -LiteralPath (Join-Path $bin 'javac.exe')) -and
            (Select-String -LiteralPath $release -Pattern '^JAVA_VERSION="21[."]' -Quiet)) {
            return $bin
        }
    }
    throw 'Set JAVA_HOME to a JDK 21 installation.'
}

# Match individual Maven coordinates. Never add arbitrary JARs or a second logging provider.
function Get-DemoLibraries([string]$coordinates) {
    foreach ($entry in ($coordinates -split '\r?\n')) {
        if (!$entry.Trim()) { continue }
        $group, $version, $names = $entry.Trim() -split '\s+'
        $folder = Join-Path $repository ($group.Replace('.', '\'))
        foreach ($name in $names) {
            $file = Join-Path $folder "$name\$version\$name-$version.jar"
            if (!(Test-Path -LiteralPath $file -PathType Leaf)) {
                throw "Missing cached dependency $file"
            }
            $file
        }
    }
}

function Get-DemoCryptoLibrary {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $candidates = @(
        (Join-Path $repository 'org\bouncycastle\bcprov-jdk18on\1.81\bcprov-jdk18on-1.81.jar'),
        'D:\softeware\DBeaver\plugins\bcprov_1.86.0.jar'
    )
    foreach ($file in $candidates) {
        if (!(Test-Path -LiteralPath $file -PathType Leaf)) { continue }
        $archive = [IO.Compression.ZipFile]::OpenRead($file)
        try {
            if ($archive.GetEntry('org/bouncycastle/crypto/generators/Argon2BytesGenerator.class')) {
                return $file
            }
        } finally { $archive.Dispose() }
    }
    throw 'Bouncy Castle with Argon2 support was not found.'
}

$jdk = Find-DemoJdk
$libs = @(Get-DemoLibraries @"
org.springframework.boot 3.5.5 spring-boot spring-boot-autoconfigure
org.springframework 6.2.10 spring-core spring-jcl spring-aop spring-beans spring-context spring-expression spring-tx spring-jdbc spring-web spring-webmvc
org.springframework.security 6.5.3 spring-security-core spring-security-config spring-security-crypto spring-security-web
org.apache.tomcat.embed 10.1.44 tomcat-embed-core tomcat-embed-el tomcat-embed-websocket
org.mybatis 3.5.19 mybatis
com.baomidou 3.5.17 mybatis-plus-core mybatis-plus-annotation
com.fasterxml.jackson.core 2.19.2 jackson-core jackson-annotations jackson-databind
com.fasterxml.jackson.datatype 2.19.2 jackson-datatype-jdk8 jackson-datatype-jsr310
com.fasterxml.jackson.module 2.19.2 jackson-module-parameter-names
com.fasterxml.jackson.dataformat 2.19.2 jackson-dataformat-yaml
io.micrometer 1.15.3 micrometer-commons micrometer-observation
org.slf4j 2.0.17 slf4j-api jul-to-slf4j
ch.qos.logback 1.5.18 logback-classic logback-core
org.yaml 2.4 snakeyaml
jakarta.annotation 2.1.1 jakarta.annotation-api
jakarta.validation 3.0.2 jakarta.validation-api
org.hibernate.validator 8.0.3.Final hibernate-validator
org.jboss.logging 3.6.1.Final jboss-logging
com.fasterxml 1.7.0 classmate
org.springdoc 2.8.9 springdoc-openapi-starter-common springdoc-openapi-starter-webmvc-api springdoc-openapi-starter-webmvc-ui
io.swagger.core.v3 2.2.30 swagger-core-jakarta swagger-models-jakarta swagger-annotations-jakarta
org.apache.commons 3.17.0 commons-lang3
org.webjars 1.1.0 webjars-locator-lite
org.webjars 5.21.0 swagger-ui
jakarta.xml.bind 4.0.2 jakarta.xml.bind-api
"@)
$libs += Get-DemoCryptoLibrary
$sourceRoots = @('src/main/java','../demo/src/main/java')
if ($Test) {
    $sourceRoots += @('src/test/java','../demo/src/test/java')
    $libs += @('src/main/resources','src/test/resources','../demo/src/test/resources')
    $libs += Get-DemoLibraries @"
org.springframework 6.2.10 spring-test
org.springframework.boot 3.5.5 spring-boot-test spring-boot-test-autoconfigure
org.junit.platform 1.12.2 junit-platform-commons junit-platform-engine junit-platform-launcher
org.junit.jupiter 5.12.2 junit-jupiter-api junit-jupiter-engine junit-jupiter-params
org.apiguardian 1.1.2 apiguardian-api
org.opentest4j 1.3.0 opentest4j
org.mockito 5.17.0 mockito-core mockito-junit-jupiter
net.bytebuddy 1.17.7 byte-buddy byte-buddy-agent
org.objenesis 3.3 objenesis
org.assertj 3.27.4 assertj-core
org.hamcrest 3.0 hamcrest
org.skyscreamer 1.5.3 jsonassert
com.vaadin.external.google 0.0.20131108.vaadin1 android-json
com.jayway.jsonpath 2.9.0 json-path
net.minidev 2.5.2 json-smart accessors-smart
org.ow2.asm 9.7.1 asm
"@
} elseif (!(Test-Path -LiteralPath (Join-Path $frontend 'dist/index.html'))) {
    & (Join-Path $frontend 'scripts/build-offline.ps1')
    if (!(Test-Path -LiteralPath (Join-Path $frontend 'dist/index.html'))) {
        throw 'Frontend build did not produce dist/index.html.'
    }
}

$oldPort = $env:FM_DEMO_PORT
$oldData = $env:FM_DEMO_HOME
if ($PSBoundParameters.ContainsKey('Port')) { $env:FM_DEMO_PORT = $Port.ToString() }
if ($DataDir) { $env:FM_DEMO_HOME = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($DataDir) }
$buildRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot 'target'))
$output = Join-Path $buildRoot ([guid]::NewGuid().ToString('N'))
Push-Location -LiteralPath $backend
try {
    [void][IO.Directory]::CreateDirectory($output)
    $classpath = (@($output) + $libs) -join ';'
    $sources = foreach ($path in $sourceRoots) {
        if (Test-Path -LiteralPath $path) {
            Get-ChildItem -LiteralPath $path -File -Recurse -Filter '*.java' | ForEach-Object { $_.FullName }
        }
    }
    $javacArgs = @('-encoding','UTF-8','-proc:none','-parameters','--release','21','-cp',$classpath,'-d',$output) + $sources
    # An argfile avoids Windows' command-line length limit and preserves spaces in paths.
    $argFile = Join-Path $output 'compile.args'
    $lines = foreach ($value in $javacArgs) { '"' + $value.Replace('\','/') + '"' }
    [IO.File]::WriteAllLines($argFile,[string[]]$lines,$utf8)
    & (Join-Path $jdk 'javac.exe') '-J-Duser.language=en' ("@" + $argFile)
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed.' }
    $javaArgs = @('-Dfile.encoding=UTF-8','-Dstdout.encoding=UTF-8','-Dstderr.encoding=UTF-8','-cp',$classpath)
    if ($OpenBrowser -and !$Test) { $javaArgs += '-Dfishminer.openBrowser=true','-Djava.awt.headless=false' }
    if ($Test) {
        $agent = $libs | Where-Object { $_ -like '*\mockito-core-5.17.0.jar' }
        $javaArgs += @("-javaagent:$agent",'com.rogerproject.fishminer.demo.UnitTestLauncher')
    } else {
        $javaArgs += 'com.rogerproject.fishminer.demo.LocalDemo'
    }
    & (Join-Path $jdk 'java.exe') @javaArgs
    if ($LASTEXITCODE -ne 0) { throw "Java exited with status $LASTEXITCODE." }
} finally {
    Pop-Location
    $env:FM_DEMO_PORT = $oldPort
    $env:FM_DEMO_HOME = $oldData
    $target = (Resolve-Path -LiteralPath $output -ErrorAction SilentlyContinue).ProviderPath
    if ($target -and ([IO.Path]::GetDirectoryName($target) -eq $buildRoot) -and
            ([IO.Path]::GetFileName($target) -match '^[a-f0-9]{32}$')) {
        Remove-Item -LiteralPath $target -Recurse -Force
    }
}
