param([switch]$Test)
$ErrorActionPreference='Stop'
$root=(Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
Push-Location -LiteralPath $root
try {
  if (-not (Test-Path 'node_modules/vue/package.json')) {
    throw 'Missing local frontend dependencies. Run npm install in frontend first.'
  }
  $temp=Join-Path $root ('web-demo-'+[Guid]::NewGuid().ToString('N'))
  New-Item -Type Directory -Path $temp | Out-Null
  Copy-Item -LiteralPath src,tests,index.html,tsconfig.json,package.json -Destination $temp -Recurse
  $utf8=[System.Text.UTF8Encoding]::new($false)
  $config=(Get-Content -Raw -Encoding UTF8 vite.config.ts) -replace "import tailwindcss from ['""]@tailwindcss/vite['""];?",'' -replace ',\s*tailwindcss\(\)',''
  [IO.File]::WriteAllText((Join-Path $temp 'vite.config.ts'), $config, $utf8)
  $styles=(Get-Content -Raw -Encoding UTF8 src/styles.css) -replace '@import [''"]tailwindcss[''"];',''
  [IO.File]::WriteAllText((Join-Path $temp 'src/styles.css'), $styles, $utf8)
  Push-Location -LiteralPath $temp
  try {
    node "$root/node_modules/vue-tsc/bin/vue-tsc.js" --noEmit
    if ($LASTEXITCODE) { throw 'Type check failed.' }
    if ($Test) {
      node "$root/node_modules/vitest/vitest.mjs" run --environment jsdom
      if ($LASTEXITCODE) { throw 'Component tests failed.' }
    }
    node "$root/node_modules/vite/bin/vite.js" build --outDir "$root/dist"
    if ($LASTEXITCODE) { throw 'Demo build failed.' }
  } finally {
    Pop-Location
    $resolved=(Resolve-Path -LiteralPath $temp).Path
    if ($resolved -eq $temp -and (Split-Path -Parent $resolved) -eq $root) {
       Remove-Item -LiteralPath $resolved -Recurse -Force
    }
  }
} finally {
  Pop-Location
}

