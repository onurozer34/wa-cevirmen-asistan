import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { renderSvgToPng } from 'file:///C:/Users/Refika%20%C3%96ZER/.gemini/antigravity/scratch/shared-toolkits/cf-wasm-media/edge-media-pipeline.mjs';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const resDir = path.resolve(__dirname, '..', 'app', 'src', 'main', 'res');

function buildLogoSvg({ round = false }) {
  const clipShape = round
    ? '<circle cx="54" cy="54" r="52"/>'
    : '<rect x="0" y="0" width="108" height="108" rx="24" ry="24"/>';

  const rimOverlay = round
    ? '<circle cx="54" cy="54" r="51.2" fill="none" stroke="#9E6FA8" stroke-opacity="0.45" stroke-width="1.6"/>'
    : '<rect x="0.8" y="0.8" width="106.4" height="106.4" rx="23.2" ry="23.2" fill="none" stroke="#9E6FA8" stroke-opacity="0.28" stroke-width="1.6"/>';

  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="192" height="192">
  <defs>
    <clipPath id="shapeClip">
      ${clipShape}
    </clipPath>
    <linearGradient id="bgGrad" x1="0" y1="0" x2="108" y2="108" gradientUnits="userSpaceOnUse">
      <stop offset="0%" stop-color="#231B29"/>
      <stop offset="100%" stop-color="#131118"/>
    </linearGradient>
    <radialGradient id="haloGrad" cx="80" cy="26" r="68" gradientUnits="userSpaceOnUse">
      <stop offset="0%" stop-color="#7B4E8A" stop-opacity="0.42"/>
      <stop offset="100%" stop-color="#7B4E8A" stop-opacity="0"/>
    </radialGradient>
    <linearGradient id="bubbleGrad" x1="44" y1="26" x2="82" y2="65" gradientUnits="userSpaceOnUse">
      <stop offset="0%" stop-color="#9E6FA8"/>
      <stop offset="100%" stop-color="#69416F"/>
    </linearGradient>
  </defs>

  <g clip-path="url(#shapeClip)">
    <rect x="0" y="0" width="108" height="108" fill="url(#bgGrad)"/>
    <rect x="0" y="0" width="108" height="108" fill="url(#haloGrad)"/>

    <g transform="translate(54 54) scale(1.16) translate(-54 -55)">
      <!-- Back-Right Global Chat Bubble -->
      <path d="M51,26 H75 C78.87,26 82,29.13 82,33 V51 C82,54.87 78.87,58 75,58 H73 L80,65 L66,58 H51 C47.13,58 44,54.87 44,51 V33 C44,29.13 47.13,26 51,26 Z" fill="url(#bubbleGrad)"/>

      <!-- Minimalist Wireframe Globe inside Back Bubble -->
      <circle cx="63" cy="42" r="10.5" fill="none" stroke="#FAF9F6" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round"/>
      <path d="M63,31.5 C67.2,34.5 67.2,49.5 63,52.5 C58.8,49.5 58.8,34.5 63,31.5 Z" fill="none" stroke="#FAF9F6" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round"/>
      <path d="M52.8,42 H73.2 M54.6,36.8 Q63,39.2 71.4,36.8 M54.6,47.2 Q63,44.8 71.4,47.2" fill="none" stroke="#FAF9F6" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round"/>

      <!-- Elevation Shadow under Front Bubble -->
      <path d="M33,47.5 H59 C62.87,47.5 66,50.63 66,54.5 V71.5 C66,75.37 62.87,78.5 59,78.5 H41 L28,85.5 L33,78.5 H33 C29.13,78.5 26,75.37 26,71.5 V54.5 C26,50.63 29.13,47.5 33,47.5 Z" fill="#000000" fill-opacity="0.32"/>

      <!-- Front-Left Translation Chat Bubble -->
      <path d="M33,46 H59 C62.87,46 66,49.13 66,53 V70 C66,73.87 62.87,77 59,77 H41 L28,84 L33,77 H33 C29.13,77 26,73.87 26,70 V53 C26,49.13 29.13,46 33,46 Z" fill="#FAF9F6"/>

      <!-- Geometric A Glyph -->
      <path d="M33.5,69.5 L39.5,54.5 L45.5,69.5 M35.8,64.8 H43.2" fill="none" stroke="#1A1A1A" stroke-width="2.7" stroke-linecap="round" stroke-linejoin="round"/>

      <!-- Bidirectional Swap Arrows -->
      <path d="M49.5,57.5 H59.5 M56.5,54.8 L59.5,57.5 L56.5,60.2 M59.5,66.5 H49.5 M52.5,63.8 L49.5,66.5 L52.5,69.2" fill="none" stroke="#69416F" stroke-width="2.3" stroke-linecap="round" stroke-linejoin="round"/>
    </g>
  </g>

  ${rimOverlay}
</svg>`;
}

const densities = [
  { dir: 'mipmap-mdpi', size: 48 },
  { dir: 'mipmap-hdpi', size: 72 },
  { dir: 'mipmap-xhdpi', size: 96 },
  { dir: 'mipmap-xxhdpi', size: 144 },
  { dir: 'mipmap-xxxhdpi', size: 192 },
];

const squareSvg = buildLogoSvg({ round: false });
const roundSvg = buildLogoSvg({ round: true });

for (const { dir, size } of densities) {
  const outDir = path.join(resDir, dir);
  fs.mkdirSync(outDir, { recursive: true });
  const sqBytes = await renderSvgToPng(squareSvg, size);
  const rdBytes = await renderSvgToPng(roundSvg, size);
  fs.writeFileSync(path.join(outDir, 'ic_launcher.png'), sqBytes);
  fs.writeFileSync(path.join(outDir, 'ic_launcher_round.png'), rdBytes);
  console.log(`Rendered ${dir} (${size}px): square=${sqBytes.length}B round=${rdBytes.length}B`);
}
