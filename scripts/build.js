import { execSync } from 'child_process';
import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const rootDir = path.resolve(__dirname, '..');

console.log('🚀 Building modern Dalil Record assets...');

// 1. Bundle src/js/app.js with esbuild
try {
    execSync('npx --yes esbuild src/js/app.js --bundle --minify --format=iife --outfile=app.js', {
        cwd: rootDir,
        stdio: 'inherit'
    });
    console.log('✅ Bundled app.js successfully');
} catch (err) {
    console.error('❌ Failed to bundle app.js with esbuild', err);
    process.exit(1);
}

// 2. Copy styles.css to root
fs.copyFileSync(
    path.join(rootDir, 'src', 'css', 'styles.css'),
    path.join(rootDir, 'styles.css')
);
console.log('✅ Copied styles.css to root');

// 3. Sync to Android Assets (including bundled offline fonts)
const androidWwwDir = path.join(rootDir, 'android', 'app', 'src', 'main', 'assets', 'www');
if (fs.existsSync(androidWwwDir)) {
    const rootAssets = [
        'index.html',
        'app.js',
        'styles.css',
        'manifest.json',
        'icon-192.png',
        'icon-512.png',
        'icon.png',
        'apple-touch-icon.png',
        'favicon.ico'
    ];
    for (const file of rootAssets) {
        const srcPath = path.join(rootDir, file);
        if (fs.existsSync(srcPath)) {
            fs.copyFileSync(srcPath, path.join(androidWwwDir, file));
        }
    }

    const fontsSrcDir = path.join(rootDir, 'fonts');
    const fontsDestDir = path.join(androidWwwDir, 'fonts');
    if (fs.existsSync(fontsSrcDir)) {
        fs.mkdirSync(fontsDestDir, { recursive: true });
        for (const fontFile of fs.readdirSync(fontsSrcDir)) {
            fs.copyFileSync(path.join(fontsSrcDir, fontFile), path.join(fontsDestDir, fontFile));
        }
    }
    console.log('✅ Synchronized all assets & bundled fonts to Android www directory');
}

console.log('🎉 Modern build completed successfully!');
