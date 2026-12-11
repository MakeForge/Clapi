import { ref } from 'vue';

declare const __CLAPI_APP_VERSION__: string;

export interface ReleaseAssetInfo {
  name: string;
  url: string;
}

export interface ReleaseAssets {
  tagName: string;
  version: string;
  releaseUrl: string;
  resolvedFromApi: boolean;
  windowsExe: ReleaseAssetInfo;
  macosDmg: ReleaseAssetInfo;
  linuxDeb: ReleaseAssetInfo;
  linuxRpm: ReleaseAssetInfo;
  linuxJar: ReleaseAssetInfo;
}

const RELEASES_PAGE_URL = 'https://github.com/MakeForge/Clapi-Desktop/releases/latest';
const RELEASES_API_URL = 'https://api.github.com/repos/MakeForge/Clapi-Desktop/releases/latest';
const CACHE_KEY = 'clapi_latest_release_v2';
const CACHE_TTL_MS = 15 * 60 * 1000;

const BUILD_VERSION = typeof __CLAPI_APP_VERSION__ === 'string' && __CLAPI_APP_VERSION__ ? __CLAPI_APP_VERSION__ : '1.0.0';

function makeDefaultRelease(version: string): ReleaseAssets {
  const tag = version.startsWith('v') ? version : `v${version}`;
  const cleanVer = version.replace(/^v/, '');
  const base = `https://github.com/MakeForge/Clapi-Desktop/releases/download/${tag}`;
  return {
    tagName: tag,
    version: cleanVer,
    releaseUrl: RELEASES_PAGE_URL,
    resolvedFromApi: false,
    windowsExe: { name: `Clapi-${cleanVer}-windows-x64.exe`, url: `${base}/Clapi-${cleanVer}-windows-x64.exe` },
    macosDmg: { name: `Clapi-${cleanVer}-macos-arm64.dmg`, url: `${base}/Clapi-${cleanVer}-macos-arm64.dmg` },
    linuxDeb: { name: `Clapi-${cleanVer}-linux-amd64.deb`, url: `${base}/Clapi-${cleanVer}-linux-amd64.deb` },
    linuxRpm: { name: `Clapi-${cleanVer}-linux-x86_64.rpm`, url: `${base}/Clapi-${cleanVer}-linux-x86_64.rpm` },
    linuxJar: { name: `Clapi-${cleanVer}-linux-x86_64.jar`, url: `${base}/Clapi-${cleanVer}-linux-x86_64.jar` },
  };
}

const sharedRelease = ref<ReleaseAssets>(makeDefaultRelease(BUILD_VERSION));
let inflightPromise: Promise<void> | null = null;

function pickAsset(
  assets: Array<{ name?: string; browser_download_url?: string }>,
  preferredSuffix: string,
  fallbackSuffix: string,
  defaultAsset: ReleaseAssetInfo,
): ReleaseAssetInfo {
  const normalized = assets
    .filter((a) => a.name && a.browser_download_url)
    .map((a) => ({
      name: a.name as string,
      lower: (a.name as string).toLowerCase(),
      url: a.browser_download_url as string,
    }));

  const exact = normalized.find((a) => a.lower.endsWith(preferredSuffix));
  if (exact) return { name: exact.name, url: exact.url };
  const fallback = normalized.find((a) => a.lower.endsWith(fallbackSuffix));
  if (fallback) return { name: fallback.name, url: fallback.url };
  return defaultAsset;
}

async function fetchLatestReleaseOnce(): Promise<void> {
  if (typeof window === 'undefined') return;

  try {
    const cachedRaw = window.sessionStorage.getItem(CACHE_KEY);
    if (cachedRaw) {
      const cached = JSON.parse(cachedRaw) as { fetchedAt: number; data: ReleaseAssets };
      if (Date.now() - cached.fetchedAt < CACHE_TTL_MS && cached.data?.tagName) {
        sharedRelease.value = cached.data;
        return;
      }
    }
  } catch {
    // Ignore storage access errors
  }

  try {
    const resp = await fetch(RELEASES_API_URL, {
      headers: { Accept: 'application/vnd.github+json' },
    });
    if (!resp.ok) return;
    const json = (await resp.json()) as {
      tag_name?: string;
      html_url?: string;
      assets?: Array<{ name?: string; browser_download_url?: string }>;
    };
    if (!json.tag_name) return;

    const defaults = makeDefaultRelease(json.tag_name);
    const assets = Array.isArray(json.assets) ? json.assets : [];
    const parsed: ReleaseAssets = {
      tagName: json.tag_name,
      version: json.tag_name.replace(/^v/, ''),
      releaseUrl: json.html_url || RELEASES_PAGE_URL,
      resolvedFromApi: true,
      windowsExe: pickAsset(assets, '-windows-x64.exe', '.exe', defaults.windowsExe),
      macosDmg: pickAsset(assets, '-macos-arm64.dmg', '.dmg', defaults.macosDmg),
      linuxDeb: pickAsset(assets, '-linux-amd64.deb', '.deb', defaults.linuxDeb),
      linuxRpm: pickAsset(assets, '-linux-x86_64.rpm', '.rpm', defaults.linuxRpm),
      linuxJar: pickAsset(assets, '-linux-x86_64.jar', '.jar', defaults.linuxJar),
    };

    sharedRelease.value = parsed;
    try {
      window.sessionStorage.setItem(CACHE_KEY, JSON.stringify({ fetchedAt: Date.now(), data: parsed }));
    } catch {
      // Ignore storage write errors
    }
  } catch {
    // Network/rate-limit failure: keep build-version defaults
  }
}

export function useLatestRelease() {
  function refresh() {
    if (typeof window === 'undefined') return;
    if (!inflightPromise) {
      inflightPromise = fetchLatestReleaseOnce().finally(() => {
        inflightPromise = null;
      });
    }
  }

  return {
    release: sharedRelease,
    refresh,
  };
}
