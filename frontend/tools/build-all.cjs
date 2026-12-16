'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { buildSync } = require('esbuild');
const ts = require('typescript');

const root = path.resolve(__dirname, '..');

function typecheck(tsconfigPath) {
  const configFile = ts.readConfigFile(tsconfigPath, ts.sys.readFile);
  if (configFile.error) {
    throw new Error(ts.formatDiagnostic(configFile.error, {
      getCanonicalFileName: (f) => f,
      getCurrentDirectory: () => root,
      getNewLine: () => '\n'
    }));
  }
  const parsed = ts.parseJsonConfigFileContent(
    configFile.config,
    ts.sys,
    path.dirname(tsconfigPath)
  );
  const program = ts.createProgram(parsed.fileNames, parsed.options);
  const diagnostics = ts.getPreEmitDiagnostics(program);
  if (diagnostics.length > 0) {
    const formatted = diagnostics.map((d) => ts.formatDiagnostic(d, {
      getCanonicalFileName: (f) => f,
      getCurrentDirectory: () => root,
      getNewLine: () => '\n'
    })).join('\n');
    throw new Error(`TypeScript errors in ${tsconfigPath}:\n${formatted}`);
  }
}

function buildBrainApi() {
  const pkgDir = path.join(root, 'packages/brain-api');
  const distDir = path.join(pkgDir, 'dist');
  fs.mkdirSync(distDir, { recursive: true });
  typecheck(path.join(pkgDir, 'tsconfig.json'));
  buildSync({
    entryPoints: [path.join(pkgDir, 'src/index.ts')],
    outfile: path.join(distDir, 'index.cjs'),
    bundle: true,
    format: 'cjs',
    platform: 'neutral',
    target: 'es2022',
    sourcemap: false
  });
  buildSync({
    entryPoints: [path.join(pkgDir, 'src/index.ts')],
    outfile: path.join(distDir, 'index.mjs'),
    bundle: true,
    format: 'esm',
    platform: 'neutral',
    target: 'es2022',
    sourcemap: false
  });
}

function buildBrainPanels() {
  const appDir = path.join(root, 'apps/kronicle-brain-panels');
  const distDir = path.join(appDir, 'dist');
  fs.mkdirSync(distDir, { recursive: true });
  typecheck(path.join(appDir, 'tsconfig.json'));
  buildSync({
    entryPoints: [path.join(appDir, 'src/main.ts')],
    outfile: path.join(distDir, 'main.js'),
    bundle: true,
    format: 'iife',
    platform: 'browser',
    target: 'es2022',
    minify: false
  });
  fs.copyFileSync(path.join(appDir, 'index.html'), path.join(distDir, 'index.html'));
  fs.copyFileSync(path.join(appDir, 'src/styles.css'), path.join(distDir, 'styles.css'));
}

buildBrainApi();
buildBrainPanels();
