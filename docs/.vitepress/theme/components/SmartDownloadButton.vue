<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import { withBase } from 'vitepress';
import { useLatestRelease } from '../composables/useLatestRelease';

type DetectedOs = 'windows' | 'macos' | 'linux' | 'other';
type DetectedLinuxDistro = 'deb' | 'rpm' | 'unknown';

const HOMEBREW_INSTALL_COMMAND = 'brew install --cask makeforge/tap/clapi';

interface DownloadOption {
  id: string;
  os: DetectedOs;
  label: string;
  detail: string;
  href: string;
  isDirect: boolean;
  copyCommand?: string;
  recommended?: boolean;
}

const detectedOs = ref<DetectedOs>('other');
const detectedLinuxDistro = ref<DetectedLinuxDistro>('unknown');
const menuOpen = ref(false);
const copiedOptionId = ref<string | null>(null);
const rootRef = ref<HTMLElement | null>(null);
const { release, refresh } = useLatestRelease();
let copyResetTimer: ReturnType<typeof setTimeout> | null = null;

function detectClientOs(): DetectedOs {
  if (typeof navigator === 'undefined') return 'other';
  const ua = (navigator.userAgent || '').toLowerCase();
  const uaDataPlatform = (
    (navigator as Navigator & { userAgentData?: { platform?: string } }).userAgentData?.platform || ''
  ).toLowerCase();
  const platform = (uaDataPlatform || navigator.platform || '').toLowerCase();

  // Keep mobile browsers pointed to the releases page instead of desktop installers
  if (/android|iphone|ipad|ipod|mobile/.test(ua)) {
    return 'other';
  }
  if (platform.includes('win') || ua.includes('windows')) {
    return 'windows';
  }
  if (platform.includes('mac') || ua.includes('macintosh') || ua.includes('mac os')) {
    return 'macos';
  }
  if (platform.includes('linux') || platform.includes('x11') || ua.includes('linux')) {
    return 'linux';
  }
  return 'other';
}

function detectLinuxDistro(): DetectedLinuxDistro {
  if (typeof navigator === 'undefined') return 'unknown';
  const ua = (navigator.userAgent || '').toLowerCase();
  if (/fedora|rhel|red hat|centos|rocky|almalinux|opensuse|suse/.test(ua)) {
    return 'rpm';
  }
  if (/ubuntu|debian|linuxmint|mint|pop!_os|elementary|zorin/.test(ua)) {
    return 'deb';
  }
  return 'unknown';
}

const primaryConfig = computed(() => {
  const r = release.value;
  if (detectedOs.value === 'windows' && r.resolvedFromApi) {
    return {
      title: `Download ${r.windowsExe.name} (${r.tagName})`,
      href: r.windowsExe.url,
      opensMenu: false,
      isDirect: true,
    };
  }
  if (detectedOs.value === 'macos') {
    return {
      title: 'Install via Homebrew (recommended) or download arm64 .dmg',
      href: withBase('/quickstart/installation#macos-apple-silicon-arm64'),
      opensMenu: true,
      isDirect: false,
    };
  }
  if (detectedOs.value === 'linux') {
    return {
      title: 'Choose Linux package (.deb, .rpm, or .jar)',
      href: r.releaseUrl,
      opensMenu: true,
      isDirect: false,
    };
  }
  return {
    title: 'Download the latest Clapi release from GitHub',
    href: r.releaseUrl,
    opensMenu: false,
    isDirect: false,
  };
});

const allOptions = computed<DownloadOption[]>(() => {
  const r = release.value;
  const direct = r.resolvedFromApi;
  const isLinux = detectedOs.value === 'linux';
  const distro = detectedLinuxDistro.value;
  const items: DownloadOption[] = [
    {
      id: 'windows',
      os: 'windows',
      label: 'Windows (x64)',
      detail: '.exe NSIS installer',
      href: direct ? r.windowsExe.url : r.releaseUrl,
      isDirect: direct,
      recommended: detectedOs.value === 'windows',
    },
    {
      id: 'macos-brew',
      os: 'macos',
      label: 'macOS — Homebrew',
      detail: HOMEBREW_INSTALL_COMMAND,
      href: withBase('/quickstart/installation#macos-apple-silicon-arm64'),
      isDirect: false,
      copyCommand: HOMEBREW_INSTALL_COMMAND,
      recommended: detectedOs.value === 'macos',
    },
    {
      id: 'macos-dmg',
      os: 'macos',
      label: 'macOS — Disk Image (Apple Silicon)',
      detail: 'arm64 .dmg',
      href: direct ? r.macosDmg.url : r.releaseUrl,
      isDirect: direct,
    },
    {
      id: 'linux-deb',
      os: 'linux',
      label: 'Linux — Debian / Ubuntu',
      detail: 'amd64 .deb',
      href: direct ? r.linuxDeb.url : r.releaseUrl,
      isDirect: direct,
      recommended: isLinux && (distro === 'deb' || distro === 'unknown'),
    },
    {
      id: 'linux-rpm',
      os: 'linux',
      label: 'Linux — Fedora / RHEL',
      detail: 'x86_64 .rpm',
      href: direct ? r.linuxRpm.url : r.releaseUrl,
      isDirect: direct,
      recommended: isLinux && (distro === 'rpm' || distro === 'unknown'),
    },
    {
      id: 'linux-jar',
      os: 'linux',
      label: 'Linux — Standalone JAR',
      detail: 'x86_64 .jar (JDK 25+)',
      href: direct ? r.linuxJar.url : r.releaseUrl,
      isDirect: direct,
    },
  ];

  if (detectedOs.value !== 'other') {
    return [
      ...items.filter((i) => i.os === detectedOs.value),
      ...items.filter((i) => i.os !== detectedOs.value),
    ];
  }
  return items;
});

function onPrimaryClick(event: MouseEvent) {
  if (primaryConfig.value.opensMenu) {
    event.preventDefault();
    menuOpen.value = !menuOpen.value;
  } else {
    menuOpen.value = false;
  }
}

function toggleMenu() {
  menuOpen.value = !menuOpen.value;
}

function closeMenu() {
  menuOpen.value = false;
}

async function onOptionClick(opt: DownloadOption, event: MouseEvent) {
  if (!opt.copyCommand) {
    closeMenu();
    return;
  }
  event.preventDefault();
  try {
    await navigator.clipboard.writeText(opt.copyCommand);
    copiedOptionId.value = opt.id;
    if (copyResetTimer) {
      clearTimeout(copyResetTimer);
    }
    copyResetTimer = setTimeout(() => {
      copiedOptionId.value = null;
    }, 1800);
  } catch {
    closeMenu();
    window.location.href = opt.href;
  }
}

function onDocumentClick(event: MouseEvent) {
  if (!menuOpen.value || !rootRef.value) return;
  if (!rootRef.value.contains(event.target as Node)) {
    menuOpen.value = false;
  }
}

function onDocumentKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && menuOpen.value) {
    menuOpen.value = false;
  }
}

onMounted(() => {
  detectedOs.value = detectClientOs();
  if (detectedOs.value === 'linux') {
    detectedLinuxDistro.value = detectLinuxDistro();
  }
  refresh();
  document.addEventListener('click', onDocumentClick);
  document.addEventListener('keydown', onDocumentKeydown);
});

onBeforeUnmount(() => {
  document.removeEventListener('click', onDocumentClick);
  document.removeEventListener('keydown', onDocumentKeydown);
  if (copyResetTimer) {
    clearTimeout(copyResetTimer);
  }
});
</script>

<template>
  <div ref="rootRef" class="smart-download">
    <div class="smart-download-group">
      <a
        class="smart-download-primary"
        :href="primaryConfig.href"
        :title="primaryConfig.title"
        :download="primaryConfig.isDirect ? '' : undefined"
        :target="!primaryConfig.isDirect && !primaryConfig.opensMenu ? '_blank' : undefined"
        :rel="!primaryConfig.isDirect && !primaryConfig.opensMenu ? 'noopener noreferrer' : undefined"
        :aria-expanded="primaryConfig.opensMenu ? menuOpen : undefined"
        @click="onPrimaryClick"
      >
        <svg class="smart-download-icon" viewBox="0 0 24 24" width="15" height="15" aria-hidden="true">
          <path
            fill="currentColor"
            d="M12 15.575q-.2 0-.375-.062T11.3 15.3l-3.6-3.6q-.3-.3-.288-.7t.288-.7q.3-.3.713-.312t.712.287L11 12.15V5q0-.425.288-.712T12 4t.713.288T13 5v7.15l1.875-1.875q.3-.3.713-.288t.712.313q.275.3.288.7t-.288.7l-3.6 3.6q-.15.15-.325.213t-.375.062M6 20q-.825 0-1.412-.587T4 18v-2q0-.425.288-.712T5 15t.713.288T6 16v2h12v-2q0-.425.288-.712T19 15t.713.288T20 16v2q0 .825-.587 1.413T18 20z"
          />
        </svg>
        <span class="smart-download-label">Download</span>
      </a>
      <button
        type="button"
        class="smart-download-caret"
        aria-label="Choose download platform"
        aria-haspopup="menu"
        :aria-expanded="menuOpen"
        @click="toggleMenu"
      >
        <svg
          class="smart-download-chevron"
          :class="{ open: menuOpen }"
          viewBox="0 0 20 20"
          width="14"
          height="14"
          aria-hidden="true"
        >
          <path
            fill="currentColor"
            d="M5.23 7.21a.75.75 0 0 1 1.06.02L10 11.168l3.71-3.938a.75.75 0 1 1 1.08 1.04l-4.25 4.5a.75.75 0 0 1-1.08 0l-4.25-4.5a.75.75 0 0 1 .02-1.06Z"
          />
        </svg>
      </button>
    </div>

    <div v-if="menuOpen" class="smart-download-menu" role="menu">
      <div class="smart-download-header">
        <span>Download Clapi</span>
        <span v-if="release.tagName" class="smart-download-version">{{ release.tagName }}</span>
      </div>

      <a
        v-for="opt in allOptions"
        :key="opt.id"
        class="smart-download-item"
        :class="{ recommended: Boolean(opt.recommended) }"
        :href="opt.href"
        :download="opt.isDirect ? '' : undefined"
        :target="!opt.isDirect && !opt.copyCommand ? '_blank' : undefined"
        :rel="!opt.isDirect && !opt.copyCommand ? 'noopener noreferrer' : undefined"
        :title="opt.copyCommand ? `Click to copy: ${opt.copyCommand}` : undefined"
        role="menuitem"
        @click="onOptionClick(opt, $event)"
      >
        <span class="smart-download-item-row">
          <span class="smart-download-item-label">{{ opt.label }}</span>
          <span class="smart-download-item-badges">
            <span v-if="opt.recommended" class="smart-download-recommended-badge">Recommended</span>
            <span v-if="opt.copyCommand" class="smart-download-copy-badge" :class="{ copied: copiedOptionId === opt.id }">
              {{ copiedOptionId === opt.id ? 'Copied!' : 'Copy' }}
            </span>
          </span>
        </span>
        <span class="smart-download-item-detail" :class="{ command: Boolean(opt.copyCommand) }">{{ opt.detail }}</span>
      </a>

      <div class="smart-download-divider" />

      <a
        class="smart-download-footer-link"
        :href="withBase('/quickstart/installation')"
        role="menuitem"
        @click="closeMenu"
      >
        Installation Guide
      </a>
      <a
        class="smart-download-footer-link"
        :href="release.releaseUrl"
        target="_blank"
        rel="noopener noreferrer"
        role="menuitem"
        @click="closeMenu"
      >
        All Releases on GitHub ↗
      </a>
    </div>
  </div>
</template>

<style scoped>
.smart-download {
  position: relative;
  display: inline-flex;
  align-items: center;
}

.smart-download-group {
  display: inline-flex;
  align-items: stretch;
  border-radius: 20px;
  overflow: hidden;
  border: 1px solid var(--vp-button-brand-border);
  background-color: var(--vp-button-brand-bg);
}

.smart-download-primary,
.smart-download-caret {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 34px;
  color: var(--vp-button-brand-text);
  background: transparent;
  font-size: 13px;
  font-weight: 600;
  line-height: 1;
  text-decoration: none;
  cursor: pointer;
  transition: background-color 0.2s ease, color 0.2s ease;
}

.smart-download-primary {
  gap: 6px;
  padding: 0 11px 0 13px;
  white-space: nowrap;
}

.smart-download-caret {
  padding: 0 10px 0 7px;
  border: none;
  border-left: 1px solid rgba(255, 255, 255, 0.22);
}

.dark .smart-download-caret {
  border-left-color: rgba(0, 0, 0, 0.22);
}

.smart-download-primary:hover,
.smart-download-caret:hover {
  background-color: var(--vp-button-brand-hover-bg);
  color: var(--vp-button-brand-hover-text);
}

.smart-download-icon {
  flex-shrink: 0;
}

.smart-download-chevron {
  transition: transform 0.15s ease;
}

.smart-download-chevron.open {
  transform: rotate(180deg);
}

.smart-download-menu {
  position: absolute;
  top: calc(100% + 8px);
  left: 0;
  min-width: 312px;
  padding: 8px;
  border-radius: 12px;
  border: 1px solid var(--vp-c-divider);
  background-color: var(--vp-c-bg-elv);
  box-shadow: var(--vp-shadow-3);
  z-index: 60;
}

.smart-download-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 10px 8px;
  font-size: 12px;
  font-weight: 600;
  color: var(--vp-c-text-2);
}

.smart-download-version {
  padding: 2px 7px;
  border-radius: 9999px;
  font-size: 11px;
  font-weight: 600;
  background: var(--vp-c-brand-soft);
  color: var(--vp-c-brand-1);
}

.smart-download-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 8px 10px;
  margin-bottom: 2px;
  border-radius: 8px;
  border: 1px solid transparent;
  text-decoration: none;
  transition: background-color 0.15s ease, border-color 0.15s ease;
}

.smart-download-item:hover {
  background-color: var(--vp-c-default-soft);
}

.smart-download-item.recommended {
  background-color: var(--vp-c-brand-soft);
  border-color: var(--vp-badge-info-border);
}

.smart-download-item.recommended .smart-download-item-label {
  color: var(--vp-c-brand-1);
}

.smart-download-item.recommended:hover {
  border-color: var(--vp-c-brand-1);
}

.smart-download-item-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.smart-download-item-badges {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}

.smart-download-recommended-badge {
  flex-shrink: 0;
  padding: 1px 6px;
  border-radius: 9999px;
  font-size: 10px;
  font-weight: 600;
  background: var(--vp-c-brand-1);
  color: var(--vp-button-brand-text);
}

.smart-download-item-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--vp-c-text-1);
  line-height: 1.3;
}

.smart-download-copy-badge {
  flex-shrink: 0;
  padding: 1px 6px;
  border-radius: 9999px;
  font-size: 10.5px;
  font-weight: 600;
  background: var(--vp-c-default-soft);
  color: var(--vp-c-text-2);
}

.smart-download-copy-badge.copied {
  background: var(--vp-c-brand-1);
  color: var(--vp-button-brand-text);
}

.smart-download-item-detail {
  font-size: 11.5px;
  color: var(--vp-c-text-2);
  line-height: 1.2;
}

.smart-download-item-detail.command {
  font-family: var(--vp-font-family-mono);
  font-size: 11px;
  color: var(--vp-c-brand-1);
}

.smart-download-divider {
  height: 1px;
  margin: 6px 4px;
  background-color: var(--vp-c-divider);
}

.smart-download-footer-link {
  display: block;
  padding: 7px 10px;
  border-radius: 8px;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--vp-c-text-2);
  text-decoration: none;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.smart-download-footer-link:hover {
  background-color: var(--vp-c-default-soft);
  color: var(--vp-c-brand-1);
}
</style>
