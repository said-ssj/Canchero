import fs from 'node:fs';
import { createHash } from 'node:crypto';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import ts from 'typescript';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const WEB_ROOT = path.resolve(__dirname, '..');
const SRC_ROOT = path.join(WEB_ROOT, 'src');
const FONTS_DIR = path.join(WEB_ROOT, 'public', 'fonts');
const FONTS_CSS_PATH = path.join(SRC_ROOT, 'styles', 'fonts.css');
const INDEX_HTML_PATH = path.join(SRC_ROOT, 'index.html');

/** El preload debe pedir la misma URL (con ?v=) que @font-face; si no, la fuente se descarga dos veces. */
export function syncPreloadVersions(html, css) {
  return html.replace(/href="(\/fonts\/[\w.-]+\.woff2)(?:\?v=[0-9a-f]+)?"/g, (match, file) => {
    const versioned = css.match(new RegExp(`url\\('(${file.replace(/[.]/g, '\\.')}\\?v=[0-9a-f]+)'\\)`));
    return versioned ? `href="${versioned[1]}"` : match;
  });
}

function writeFontsCss(css) {
  fs.writeFileSync(FONTS_CSS_PATH, css, 'utf8');
  const html = fs.readFileSync(INDEX_HTML_PATH, 'utf8');
  fs.writeFileSync(INDEX_HTML_PATH, syncPreloadVersions(html, css), 'utf8');
}

const CHROME_UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36';

// Dynamic icons computed via functions/signals across templates
const EXTRA_DYNAMIC_ICONS = [
  'account_circle',
  'clear_day',
  'clear_night',
  'done',
  'done_all',
  'expand_less',
  'favorite',
  'favorite_border',
  'foggy',
  'notifications_active',
  'notifications_none',
  'partly_cloudy_day',
  'partly_cloudy_night',
  'password',
  'pause',
  'pause_circle',
  'picture_as_pdf',
  'play_arrow',
  'play_circle',
  'rainy',
  'remove_circle',
  'task_alt',
  'thunderstorm',
  'visibility',
  'visibility_off',
  'weather_snowy',
];

export function collectAppIcons(dir = SRC_ROOT) {
  const icons = new Set(EXTRA_DYNAMIC_ICONS);
  function addExpression(expression) {
    if (ts.isStringLiteralLike(expression) && /^[a-z0-9_]+$/.test(expression.text)) {
      icons.add(expression.text);
    } else if (ts.isConditionalExpression(expression)) {
      addExpression(expression.whenTrue);
      addExpression(expression.whenFalse);
    } else if (ts.isParenthesizedExpression(expression)) {
      addExpression(expression.expression);
    } else if (ts.isBinaryExpression(expression)
      && [ts.SyntaxKind.BarBarToken, ts.SyntaxKind.QuestionQuestionToken].includes(expression.operatorToken.kind)) {
      addExpression(expression.left);
      addExpression(expression.right);
    }
  }
  function collectDynamicIcons(content, filename) {
    const source = ts.createSourceFile(filename, content, ts.ScriptTarget.Latest, true);
    function visit(node) {
      if (ts.isPropertyAssignment(node) && /^(icon|icono)$/.test(node.name.getText(source).replace(/['"]/g, ''))) {
        addExpression(node.initializer);
      }
      if (ts.isVariableDeclaration(node) && /(?:icon|icono)$/i.test(node.name.getText(source)) && node.initializer) {
        addExpression(node.initializer);
      }
      ts.forEachChild(node, visit);
    }
    visit(source);
  }
  function collectTemplateIcon(value) {
    const val = value.trim();
    if (/^[a-z0-9_]+$/.test(val)) icons.add(val);
    else if (val.startsWith('{{') && val.endsWith('}}')) {
      const source = ts.createSourceFile('icon.ts', `const icon = (${val.slice(2, -2)});`, ts.ScriptTarget.Latest, true);
      const declaration = source.statements[0]?.declarationList?.declarations[0];
      if (declaration?.initializer) addExpression(declaration.initializer);
    }
  }
  function walk(current) {
    for (const entry of fs.readdirSync(current, { withFileTypes: true })) {
      const fullPath = path.join(current, entry.name);
      if (entry.isDirectory()) {
        walk(fullPath);
        continue;
      }
      if (!/\.(html|ts)$/.test(entry.name) || entry.name.endsWith('.spec.ts')) {
        continue;
      }
      const content = fs.readFileSync(fullPath, 'utf8');
      if (entry.name.endsWith('.ts')) collectDynamicIcons(content, fullPath);
      for (const m of content.matchAll(/<mat-icon[^>]*>([^<]*)<\/mat-icon\s*>/g)) {
        collectTemplateIcon(m[1]);
      }
      for (const m of content.matchAll(/material-symbols-outlined[^>]*>([^<]*)<\/span\s*>/g)) {
        collectTemplateIcon(m[1]);
      }
      for (const m of content.matchAll(/(?:icon|icono)\s*[:=]\s*['"]([a-z0-9_]+)['"]/g)) {
        icons.add(m[1]);
      }
    }
  }
  walk(dir);
  return [...icons].sort();
}

async function fetchText(url) {
  const res = await fetch(url, { headers: { 'User-Agent': CHROME_UA } });
  if (!res.ok) {
    const body = await res.text().catch(() => '');
    throw new Error(`Error ${res.status} fetching ${url}: ${body.slice(0, 200)}`);
  }
  return res.text();
}

async function downloadBinary(url, destPath) {
  const res = await fetch(url, { headers: { 'User-Agent': CHROME_UA } });
  if (!res.ok) {
    throw new Error(`Error ${res.status} downloading ${url}`);
  }
  const buf = Buffer.from(await res.arrayBuffer());
  if (buf.subarray(0, 4).toString('ascii') !== 'wOF2') {
    throw new Error(`Invalid wOFF2 header in downloaded font: ${destPath}`);
  }
  fs.writeFileSync(destPath, buf);
  return buf.length;
}

function parseFontFaces(cssText) {
  const blocks = [];
  for (const m of cssText.matchAll(/@font-face\s*\{([\s\S]*?)\}/g)) {
    const body = m[1];
    const family = body.match(/font-family:\s*['"]([^'"]+)['"]/)?.[1] ?? '';
    const weight = body.match(/font-weight:\s*([^;]+);/)?.[1]?.trim() ?? '400';
    const src = body.match(/src:\s*url\((https:\/\/[^)]+)\)/)?.[1] ?? '';
    const unicodeRange = body.match(/unicode-range:\s*([^;]+);/)?.[1]?.trim() ?? '';
    const commentStart = cssText.lastIndexOf('/*', m.index);
    const commentEnd = cssText.lastIndexOf('*/', m.index);
    const subset =
      commentStart >= 0 && commentEnd > commentStart
        ? cssText.slice(commentStart + 2, commentEnd).trim()
        : '';
    blocks.push({ family, weight, src, unicodeRange, subset });
  }
  return blocks;
}

async function main() {
  fs.mkdirSync(FONTS_DIR, { recursive: true });
  const icons = collectAppIcons(SRC_ROOT);
  console.log(`Detected ${icons.length} Material Symbols icons.`);

  if (process.argv.includes('--icons-only')) {
    const css = await fetchText(
      `https://fonts.googleapis.com/css2?family=Material+Symbols+Outlined:opsz,wght,FILL,GRAD@24,400..500,0..1,0&icon_names=${icons.join(',')}&display=swap`,
    );
    const face = parseFontFaces(css)[0];
    if (!face) throw new Error('Could not locate Material Symbols WOFF2 face.');
    const file = path.join(FONTS_DIR, 'material-symbols-outlined-subset.woff2');
    await downloadBinary(face.src, file);
    const version = createHash('sha256').update(fs.readFileSync(file)).digest('hex').slice(0, 16);
    const current = fs.readFileSync(FONTS_CSS_PATH, 'utf8');
    const materialFace = /@font-face\s*\{(?=[^}]*font-family:\s*['"]Material Symbols Outlined['"])[^}]*\}/;
    if (!materialFace.test(current)) throw new Error('Material Symbols declaration not found.');
    const updated = current.replace(materialFace, `@font-face {
  font-family: 'Material Symbols Outlined';
  font-style: normal;
  font-weight: ${face.weight};
  font-display: swap;
  src: url('/fonts/material-symbols-outlined-subset.woff2?v=${version}') format('woff2');
}`).replace(/\(\d+ subsetted icons\)/, `(${icons.length} subsetted icons)`);
    writeFontsCss(updated);
    console.log(`Material Symbols synced (${icons.length} icons); text fonts preserved.`);
    return;
  }

  const jakartaCss = await fetchText(
    'https://fonts.googleapis.com/css2?family=Plus+Jakarta+Sans:wght@400..800&display=swap',
  );
  const outfitCss = await fetchText(
    'https://fonts.googleapis.com/css2?family=Outfit:wght@600..800&display=swap',
  );
  const symbolsCss = await fetchText(
    `https://fonts.googleapis.com/css2?family=Material+Symbols+Outlined:opsz,wght,FILL,GRAD@24,400..500,0..1,0&icon_names=${icons.join(',')}&display=swap`,
  );

  const jakartaFaces = parseFontFaces(jakartaCss).filter((f) => f.subset === 'latin');
  const outfitFaces = parseFontFaces(outfitCss).filter((f) => f.subset === 'latin');
  const symbolsFaces = parseFontFaces(symbolsCss);

  if (!jakartaFaces.length || !outfitFaces.length || !symbolsFaces.length) {
    throw new Error('Could not locate expected WOFF2 font faces from Google Fonts.');
  }

  const jakartaBytes = await downloadBinary(
    jakartaFaces[0].src,
    path.join(FONTS_DIR, 'plus-jakarta-sans-latin.woff2'),
  );
  const outfitBytes = await downloadBinary(
    outfitFaces[0].src,
    path.join(FONTS_DIR, 'outfit-latin.woff2'),
  );
  const symbolsBytes = await downloadBinary(
    symbolsFaces[0].src,
    path.join(FONTS_DIR, 'material-symbols-outlined-subset.woff2'),
  );

  const fontUrl = (name) => `/fonts/${name}?v=${createHash('sha256').update(fs.readFileSync(path.join(FONTS_DIR, name))).digest('hex').slice(0, 16)}`;
  const generatedCss = `/* Auto-generated by scripts/sync-fonts.mjs (${icons.length} subsetted icons) */

@font-face {
  font-family: 'Plus Jakarta Sans';
  font-style: normal;
  font-weight: ${jakartaFaces[0].weight};
  font-display: swap;
  src: url('${fontUrl('plus-jakarta-sans-latin.woff2')}') format('woff2');
  unicode-range: ${jakartaFaces[0].unicodeRange};
}

@font-face {
  font-family: 'Outfit';
  font-style: normal;
  font-weight: ${outfitFaces[0].weight};
  font-display: swap;
  src: url('${fontUrl('outfit-latin.woff2')}') format('woff2');
  unicode-range: ${outfitFaces[0].unicodeRange};
}

@font-face {
  font-family: 'Material Symbols Outlined';
  font-style: normal;
  font-weight: ${symbolsFaces[0].weight};
  font-display: swap;
  src: url('${fontUrl('material-symbols-outlined-subset.woff2')}') format('woff2');
}
`;

  writeFontsCss(generatedCss);
  console.log(
    `Fonts synced: Plus Jakarta Sans (${(jakartaBytes / 1024).toFixed(1)} KB), ` +
      `Outfit (${(outfitBytes / 1024).toFixed(1)} KB), ` +
      `Material Symbols Outlined subset (${(symbolsBytes / 1024).toFixed(1)} KB).`,
  );
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) main().catch((err) => {
  console.error(err);
  process.exit(1);
});
