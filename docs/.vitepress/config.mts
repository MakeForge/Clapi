import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vitepress';

const base = process.env.GITHUB_PAGES ? '/Clapi-Desktop/' : '/';
const __dirname = path.dirname(fileURLToPath(import.meta.url));
const gradlePropsPath = path.resolve(__dirname, '../../gradle.properties');
const appVersionMatch = fs.existsSync(gradlePropsPath)
  ? fs.readFileSync(gradlePropsPath, 'utf-8').match(/^appVersion\s*=\s*(.+)$/m)
  : null;
const appVersion = appVersionMatch ? appVersionMatch[1].trim() : '1.0.0';

export default defineConfig({
  title: 'Clapi',
  description: 'Documentation for Clapi — Bullshit-Free API Client & MCP Workbench',
  base,
  cleanUrls: true,
  vite: {
    define: {
      __CLAPI_APP_VERSION__: JSON.stringify(appVersion),
    },
  },

  head: [
    ['link', { rel: 'icon', href: `${base}logo.svg`, type: 'image/svg+xml' }],
    ['link', { rel: 'alternate icon', href: `${base}favicon.ico` }],
    ['link', { rel: 'mask-icon', href: `${base}logo.svg`, color: '#ffffff' }],
    ['meta', { name: 'theme-color', content: '#6750a4' }]
  ],

  themeConfig: {
    logo: '/logo.svg',
    siteTitle: 'Clapi',
    appearance: 'dark',
    nav: [
      {
        text: 'Quickstart',
        items: [
          { text: 'Installation', link: '/quickstart/installation' },
          { text: 'Quickstart', link: '/quickstart/quickstart' },
          { text: 'Migrating to Clapi', link: '/quickstart/migrate-to-clapi' },
          { text: 'Core Concepts', link: '/quickstart/core-concepts' }
        ],
        activeMatch: '/quickstart/'
      },
      {
        text: 'Protocols',
        items: [
          { text: 'HTTP / REST', link: '/protocols/http/' },
          { text: 'GraphQL', link: '/protocols/graphql/' },
          { text: 'WebSocket', link: '/protocols/websocket/' },
          { text: 'gRPC', link: '/protocols/grpc/' },
          { text: 'RabbitMQ (AMQP)', link: '/protocols/rabbitmq/' },
          { text: 'Model Context Protocol (MCP)', link: '/protocols/mcp/' },
          { text: 'Realtime Streams (SSE/MQTT)', link: '/protocols/realtime/' }
        ],
        activeMatch: '/protocols/'
      },
      {
        text: 'Organization',
        items: [
          {
            text: 'Workspace',
            items: [
              { text: 'Collections & Folders', link: '/organization/workspace/collections' },
              { text: 'Request Defaults', link: '/organization/workspace/request-defaults' },
              { text: 'Execution History', link: '/organization/workspace/execution-history' },
              { text: 'Protobuf Settings', link: '/organization/workspace/protobuf-settings' }
            ]
          },
          {
            text: 'Variables & Environments',
            items: [
              { text: 'Variables', link: '/organization/environments/variables' },
              { text: 'Dynamic Variables', link: '/organization/environments/dynamic-variables' },
              { text: 'Environments', link: '/organization/environments/environments' },
              { text: 'Secret Managers', link: '/organization/environments/secret-managers' }
            ]
          },
          {
            text: 'Git Collaboration',
            items: [
              { text: 'Git Sync Collaboration', link: '/organization/collaboration/git-sync-overview' },
              { text: 'In-App Git Operations', link: '/organization/collaboration/git-operations' },
              { text: 'Team Workflows & PRs', link: '/organization/collaboration/team-workflows' }
            ]
          }
        ],
        activeMatch: '/organization/'
      },
      {
        text: 'Automation',
        items: [
          {
            text: 'MCP Server',
            items: [
              { text: 'Overview & Setup', link: '/automation/mcp-server/' },
              { text: 'Resources', link: '/automation/mcp-server/resources' },
              { text: 'Tools', link: '/automation/mcp-server/tools' }
            ]
          },
          {
            text: 'Mock Servers',
            items: [
              { text: 'Overview & Quickstart', link: '/automation/mock-servers/' },
              { text: 'HTTP Mock Server', link: '/automation/mock-servers/http' },
              { text: 'GraphQL Mock Server', link: '/automation/mock-servers/graphql' },
              { text: 'gRPC Mock Server', link: '/automation/mock-servers/grpc' },
              { text: 'YAML Schema Reference', link: '/automation/mock-servers/yaml-reference' },
              { text: 'Dynamic Responses & Faker', link: '/automation/mock-servers/dynamic-responses' },
              { text: 'Storage & Git Sync', link: '/automation/mock-servers/git-sync' }
            ]
          },
          {
            text: 'Scripting',
            items: [
              { text: 'V8 Scripting Engine', link: '/automation/engine-architecture' },
              { text: 'Pre-Request Scripting', link: '/automation/pre-request' },
              { text: 'Post-Response Assertions', link: '/automation/post-response-tests' },
              { text: 'Scripting API Reference', link: '/automation/api-reference' }
            ]
          }
        ],
        activeMatch: '/automation/'
      },
      {
        text: 'Settings',
        items: [
          { text: 'Keyboard Shortcuts', link: '/settings/shortcuts' },
          { text: 'Settings & Proxy', link: '/settings/settings' },
          { text: 'Import & Export', link: '/settings/import-export/import' },
          {
            text: 'About',
            items: [
              { text: 'SBOM & Vulnerability Audits', link: '/settings/about/sbom-vulnerabilities' },
              { text: 'Zero Telemetry Guarantee', link: '/settings/about/zero-telemetry' },
              { text: 'Techstack', link: '/settings/about/techstack' },
              { text: 'Encrypted Credentials', link: '/settings/about/encrypted-credentials' }
            ]
          }
        ],
        activeMatch: '/settings/'
      }
    ],

    sidebar: {
      '/quickstart/': [
        {
          text: 'Quickstart',
          items: [
            { text: 'Installation', link: '/quickstart/installation' },
            { text: 'Quickstart', link: '/quickstart/quickstart' },
            { text: 'Migrating to Clapi', link: '/quickstart/migrate-to-clapi' },
            { text: 'Core Concepts', link: '/quickstart/core-concepts' }
          ]
        }
      ],
      '/protocols/': [
        {
          text: 'HTTP / REST',
          collapsed: false,
          items: [
            { text: 'HTTP Overview', link: '/protocols/http/' },
            { text: 'URL Parameters & Query', link: '/protocols/http/parameters' },
            { text: 'Headers & Inheritance', link: '/protocols/http/headers' },
            { text: 'Request Body Formats', link: '/protocols/http/body' },
            { text: 'Authentication Methods', link: '/protocols/http/authentication' },
            { text: 'Response Viewer & Metrics', link: '/protocols/http/response-viewer' },
            { text: 'cURL Integration', link: '/protocols/http/curl' }
          ]
        },
        {
          text: 'GraphQL',
          collapsed: false,
          items: [
            { text: 'GraphQL Overview', link: '/protocols/graphql/' },
            { text: 'Query & Mutation Editor', link: '/protocols/graphql/queries' },
            { text: 'Query Variables', link: '/protocols/graphql/variables' },
            { text: 'Schema Introspection', link: '/protocols/graphql/introspection' },
            { text: 'GraphQL Authentication', link: '/protocols/graphql/auth' }
          ]
        },
        {
          text: 'WebSocket',
          collapsed: false,
          items: [
            { text: 'WebSocket Overview', link: '/protocols/websocket/' },
            { text: 'Connection & Handshake', link: '/protocols/websocket/connection' },
            { text: 'Message Composer', link: '/protocols/websocket/composer' },
            { text: 'Live Stream Log & Filter', link: '/protocols/websocket/message-log' },
            { text: 'Lifecycle & Heartbeats', link: '/protocols/websocket/lifecycle' }
          ]
        },
        {
          text: 'gRPC',
          collapsed: false,
          items: [
            { text: 'gRPC Overview', link: '/protocols/grpc/' },
            { text: 'Protobuf Management', link: '/protocols/grpc/proto-management' },
            { text: 'Server Reflection', link: '/protocols/grpc/reflection' },
            { text: 'Method Selection & RPC', link: '/protocols/grpc/method-invocation' },
            { text: 'JSON-to-Protobuf Composer', link: '/protocols/grpc/message-composer' },
            { text: 'Metadata & Headers', link: '/protocols/grpc/metadata' },
            { text: 'TLS & Client Certificates', link: '/protocols/grpc/tls' }
          ]
        },
        {
          text: 'RabbitMQ (AMQP)',
          collapsed: false,
          items: [
            { text: 'RabbitMQ Overview', link: '/protocols/rabbitmq/' },
            { text: 'Publish & Subscribe', link: '/protocols/rabbitmq/publish-subscribe' },
            { text: 'RPC (Request-Reply)', link: '/protocols/rabbitmq/rpc' },
            { text: 'Authentication & TLS', link: '/protocols/rabbitmq/auth' }
          ]
        },
        {
          text: 'Model Context Protocol (MCP)',
          collapsed: false,
          items: [
            { text: 'MCP Overview', link: '/protocols/mcp/' },
            { text: 'Transports (HTTP, SSE, Stdio)', link: '/protocols/mcp/transports' },
            { text: 'Tools Discovery & Execution', link: '/protocols/mcp/tools' },
            { text: 'Resources & Subscriptions', link: '/protocols/mcp/resources' },
            { text: 'Prompts & LLM Sampling', link: '/protocols/mcp/prompts' },
            { text: 'MCP OAuth 2.1 & Auth', link: '/protocols/mcp/auth' },
            { text: 'JSON-RPC Activity Log', link: '/protocols/mcp/activity-log' }
          ]
        },
        {
          text: 'Realtime Streams',
          collapsed: false,
          items: [
            { text: 'SSE, Socket.IO & MQTT', link: '/protocols/realtime/' }
          ]
        }
      ],
      '/organization/': [
        {
          text: 'Workspace',
          items: [
            { text: 'Collections & Folders', link: '/organization/workspace/collections' },
            { text: 'Request Defaults', link: '/organization/workspace/request-defaults' },
            { text: 'Execution History', link: '/organization/workspace/execution-history' },
            { text: 'Protobuf Settings', link: '/organization/workspace/protobuf-settings' }
          ]
        },
        {
          text: 'Variables & Environments',
          items: [
            { text: 'Variables', link: '/organization/environments/variables' },
            { text: 'Dynamic Variables', link: '/organization/environments/dynamic-variables' },
            { text: 'Environments', link: '/organization/environments/environments' },
            { text: 'Secret Managers', link: '/organization/environments/secret-managers' }
          ]
        },
        {
          text: 'Git Collaboration',
          items: [
            { text: 'Git Sync Collaboration', link: '/organization/collaboration/git-sync-overview' },
            { text: 'In-App Git Operations', link: '/organization/collaboration/git-operations' },
            { text: 'Team Workflows & PRs', link: '/organization/collaboration/team-workflows' }
          ]
        }
      ],
      '/automation/': [
        {
          text: 'MCP Server',
          items: [
            { text: 'Overview & Setup', link: '/automation/mcp-server/' },
            { text: 'Resources', link: '/automation/mcp-server/resources' },
            { text: 'Tools', link: '/automation/mcp-server/tools' }
          ]
        },
        {
          text: 'Mock Servers',
          items: [
            { text: 'Overview & Quickstart', link: '/automation/mock-servers/' },
            { text: 'HTTP Mock Server', link: '/automation/mock-servers/http' },
            { text: 'GraphQL Mock Server', link: '/automation/mock-servers/graphql' },
            { text: 'gRPC Mock Server', link: '/automation/mock-servers/grpc' },
            { text: 'YAML Schema Reference', link: '/automation/mock-servers/yaml-reference' },
            { text: 'Dynamic Responses & Faker', link: '/automation/mock-servers/dynamic-responses' },
            { text: 'Storage & Git Sync', link: '/automation/mock-servers/git-sync' }
          ]
        },
        {
          text: 'Scripting',
          items: [
            { text: 'V8 Engine Architecture', link: '/automation/engine-architecture' },
            { text: 'Pre-Request Scripting', link: '/automation/pre-request' },
            { text: 'Post-Response Assertions', link: '/automation/post-response-tests' },
            { text: 'Scripting API Reference', link: '/automation/api-reference' }
          ]
        }
      ],
      '/settings/': [
        {
          text: 'Settings',
          items: [
            { text: 'Keyboard Shortcuts', link: '/settings/shortcuts' },
            { text: 'Settings & Proxy', link: '/settings/settings' },
            { text: 'Architecture Deep Dive', link: '/settings/architecture' }
          ]
        },
        {
          text: 'Import & Export',
          items: [
            { text: 'Importing Specifications', link: '/settings/import-export/import' },
            { text: 'Exporting Workspaces', link: '/settings/import-export/export' }
          ]
        },
        {
          text: 'About',
          items: [
            { text: 'SBOM & Vulnerability Audits', link: '/settings/about/sbom-vulnerabilities' },
            { text: 'Zero Telemetry Guarantee', link: '/settings/about/zero-telemetry' },
            { text: 'Techstack', link: '/settings/about/techstack' },
            { text: 'Encrypted Credentials', link: '/settings/about/encrypted-credentials' }
          ]
        }
      ]
    },

    search: {
      provider: 'local',
      options: {
        detailedView: true,
        miniSearch: {
          searchOptions: {
            fuzzy: 0.2,
            prefix: true,
            boost: { title: 4, heading: 2, content: 1 }
          }
        }
      }
    },

    socialLinks: [
      { icon: 'github', link: 'https://github.com/MakeForge/Clapi-Desktop' }
    ],

    footer: {
      message: 'Released under the Apache-2.0 License',
      copyright: 'Copyright © 2026 MakeForge'
    }
  },

  markdown: {
    codeTransformers: [
      {
        pre(node) {
          node.properties['v-pre'] = '';
        }
      }
    ],
    config(md) {
      const defaultCodeInline = md.renderer.rules.code_inline;
      md.renderer.rules.code_inline = (tokens, idx, options, env, self) => {
        const token = tokens[idx];
        if (token.content.includes('{{') || token.content.includes('}}')) {
          token.attrSet('v-pre', '');
        }
        return defaultCodeInline
          ? defaultCodeInline(tokens, idx, options, env, self)
          : self.renderToken(tokens, idx, options);
      };
    }
  }
});
