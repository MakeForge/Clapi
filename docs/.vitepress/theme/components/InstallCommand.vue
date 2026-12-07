<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useLatestRelease } from '../composables/useLatestRelease';

type InstallTarget = 'windows' | 'windows-exe' | 'linux-deb' | 'linux-rpm' | 'macos' | 'macos-dmg' | 'linux-jar';

const MICROSOFT_STORE_URL = 'https://apps.microsoft.com/detail/9N7ZLTZR3Z0Z';

interface Token {
  text: string;
  kind?: 'cmd' | 'flag' | 'arg' | 'op' | 'plain';
}

interface MetaLink {
  label: string;
  href: string;
}

const props = defineProps<{
  target: InstallTarget;
}>();

const { release, refresh } = useLatestRelease();
const copied = ref(false);

onMounted(() => {
  refresh();
});

const TOKEN_STYLES: Record<NonNullable<Token['kind']>, string> = {
  cmd: '--shiki-light:#6F42C1;--shiki-dark:#B392F0;',
  flag: '--shiki-light:#005CC5;--shiki-dark:#79B8FF;',
  arg: '--shiki-light:#032F62;--shiki-dark:#9ECBFF;',
  op: '--shiki-light:#D73A49;--shiki-dark:#F97583;',
  plain: '--shiki-light:#24292E;--shiki-dark:#E1E4E8;',
};

const spec = computed(() => {
  const r = release.value;
  switch (props.target) {
    case 'windows': {
      const tokens: Token[] = [
        { text: 'winget', kind: 'cmd' },
        { text: ' install', kind: 'arg' },
        { text: ' --name', kind: 'flag' },
        { text: ' Clapi', kind: 'arg' },
        { text: ' --exact', kind: 'flag' },
        { text: ' --source', kind: 'flag' },
        { text: ' msstore', kind: 'arg' },
      ];
      return {
        buttonOnly: false,
        lang: 'powershell',
        asset: r.windowsExe,
        tokens,
        command: tokens.map((t) => t.text).join(''),
        metaLink: {
          label: 'Open in Microsoft Store ↗',
          href: MICROSOFT_STORE_URL,
        } as MetaLink,
      };
    }
    case 'windows-exe':
      return {
        buttonOnly: true,
        lang: '',
        asset: r.windowsExe,
        tokens: [] as Token[],
        command: '',
        metaLink: undefined as MetaLink | undefined,
      };
    case 'linux-deb': {
      const tokens: Token[] = [
        { text: 'curl', kind: 'cmd' },
        { text: ' -fSLO', kind: 'flag' },
        { text: ` ${r.linuxDeb.url}`, kind: 'arg' },
        { text: ' && ', kind: 'op' },
        { text: 'sudo', kind: 'cmd' },
        { text: ' apt', kind: 'arg' },
        { text: ' install', kind: 'arg' },
        { text: ` ./${r.linuxDeb.name}`, kind: 'arg' },
      ];
      return {
        buttonOnly: false,
        lang: 'bash',
        asset: r.linuxDeb,
        tokens,
        command: tokens.map((t) => t.text).join(''),
      };
    }
    case 'linux-rpm': {
      const tokens: Token[] = [
        { text: 'sudo', kind: 'cmd' },
        { text: ' dnf', kind: 'arg' },
        { text: ' install', kind: 'arg' },
        { text: ` ${r.linuxRpm.url}`, kind: 'arg' },
      ];
      return {
        buttonOnly: false,
        lang: 'bash',
        asset: r.linuxRpm,
        tokens,
        command: tokens.map((t) => t.text).join(''),
      };
    }
    case 'macos': {
      const tokens: Token[] = [
        { text: 'brew', kind: 'cmd' },
        { text: ' install', kind: 'arg' },
        { text: ' --cask', kind: 'flag' },
        { text: ' makeforge/tap/clapi', kind: 'arg' },
      ];
      return {
        buttonOnly: false,
        lang: 'bash',
        asset: r.macosDmg,
        tokens,
        command: tokens.map((t) => t.text).join(''),
      };
    }
    case 'macos-dmg': {
      const tokens: Token[] = [
        { text: 'curl', kind: 'cmd' },
        { text: ' -fSLO', kind: 'flag' },
        { text: ` ${r.macosDmg.url}`, kind: 'arg' },
        { text: ' && ', kind: 'op' },
        { text: 'open', kind: 'cmd' },
        { text: ` ${r.macosDmg.name}`, kind: 'arg' },
      ];
      return {
        buttonOnly: false,
        lang: 'bash',
        asset: r.macosDmg,
        tokens,
        command: tokens.map((t) => t.text).join(''),
      };
    }
    case 'linux-jar': {
      const tokens: Token[] = [
        { text: 'curl', kind: 'cmd' },
        { text: ' -fSLO', kind: 'flag' },
        { text: ` ${r.linuxJar.url}`, kind: 'arg' },
        { text: ' && ', kind: 'op' },
        { text: 'java', kind: 'cmd' },
        { text: ' -jar', kind: 'flag' },
        { text: ` ${r.linuxJar.name}`, kind: 'arg' },
      ];
      return {
        buttonOnly: false,
        lang: 'bash',
        asset: r.linuxJar,
        tokens,
        command: tokens.map((t) => t.text).join(''),
      };
    }
  }
});

const downloadHref = computed(() =>
  release.value.resolvedFromApi ? spec.value.asset.url : release.value.releaseUrl,
);

async function copyCommand() {
  try {
    await navigator.clipboard.writeText(spec.value.command);
    copied.value = true;
    setTimeout(() => {
      copied.value = false;
    }, 1800);
  } catch {
    // Fallback ignored if clipboard API is unavailable
  }
}
</script>

<template>
  <div v-if="spec.buttonOnly" class="install-download-only">
    <a
      class="install-download-btn"
      :href="downloadHref"
      :download="release.resolvedFromApi ? '' : undefined"
      :target="!release.resolvedFromApi ? '_blank' : undefined"
      :rel="!release.resolvedFromApi ? 'noopener noreferrer' : undefined"
    >
      <svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true">
        <path
          fill="currentColor"
          d="M12 15.575q-.2 0-.375-.062T11.3 15.3l-3.6-3.6q-.3-.3-.288-.7t.288-.7q.3-.3.713-.312t.712.287L11 12.15V5q0-.425.288-.712T12 4t.713.288T13 5v7.15l1.875-1.875q.3-.3.713-.288t.712.313q.275.3.288.7t-.288.7l-3.6 3.6q-.15.15-.325.213t-.375.062M6 20q-.825 0-1.412-.587T4 18v-2q0-.425.288-.712T5 15t.713.288T6 16v2h12v-2q0-.425.288-.712T19 15t.713.288T20 16v2q0 .825-.587 1.413T18 20z"
        />
      </svg>
      <span>Download {{ spec.asset.name }}</span>
    </a>
  </div>

  <div v-else class="install-cmd-wrap">
    <div :class="`language-${spec.lang}`" class="vp-adaptive-theme">
      <button
        type="button"
        title="Copy Code"
        class="copy"
        :class="{ copied }"
        @click="copyCommand"
      />
      <span class="lang">{{ spec.lang }}</span>
      <pre class="shiki shiki-themes github-light github-dark vp-code" tabindex="0"><code><span class="line"><span v-for="(token, idx) in spec.tokens" :key="idx" :style="TOKEN_STYLES[token.kind || 'plain']">{{ token.text }}</span></span></code></pre>
    </div>
    <div class="install-cmd-meta">
      <a
        v-if="spec.metaLink"
        class="install-cmd-direct"
        :href="spec.metaLink.href"
        target="_blank"
        rel="noopener noreferrer"
      >
        {{ spec.metaLink.label }}
      </a>
      <a
        v-else
        class="install-cmd-direct"
        :href="downloadHref"
        :download="release.resolvedFromApi ? '' : undefined"
        :target="!release.resolvedFromApi ? '_blank' : undefined"
        :rel="!release.resolvedFromApi ? 'noopener noreferrer' : undefined"
      >
        Direct download: {{ spec.asset.name }}
      </a>
    </div>
  </div>
</template>

<style scoped>
.install-download-only {
  margin: 14px 0 18px;
}

.install-download-btn {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 10px 18px;
  border-radius: 20px;
  border: 1px solid var(--vp-button-brand-border);
  background-color: var(--vp-button-brand-bg);
  color: var(--vp-button-brand-text) !important;
  font-size: 14px;
  font-weight: 600;
  text-decoration: none !important;
  transition: background-color 0.2s ease, color 0.2s ease;
}

.install-download-btn:hover {
  background-color: var(--vp-button-brand-hover-bg);
  color: var(--vp-button-brand-hover-text) !important;
}

.install-cmd-wrap {
  margin: 12px 0 18px;
}

.install-cmd-meta {
  margin-top: -8px;
  font-size: 13px;
}

.install-cmd-direct {
  color: var(--vp-c-brand-1);
  text-decoration: none;
  font-weight: 500;
}

.install-cmd-direct:hover {
  text-decoration: underline;
}
</style>
