# syntax=docker/dockerfile:1

# Two images from one file: `viewer` serves the app, `relay` joins Minecraft
# servers with browsers. Both are built with Bun and run by Bun without a shell.
#   docker build --target viewer -t replay-viewer .
#   docker build --target relay  -t replay-relay .
ARG BUN_VERSION=1.4

FROM oven/bun:${BUN_VERSION} AS build
WORKDIR /app
COPY package.json bun.lock bunfig.toml ./
RUN --mount=type=cache,target=/root/.bun/install/cache bun install --frozen-lockfile
COPY . .
RUN bun run build

FROM oven/bun:${BUN_VERSION}-distroless AS viewer
WORKDIR /app
ENV NODE_ENV=production \
    HOST=0.0.0.0 \
    PORT=3000
COPY --from=build --chown=65532:65532 /app/build ./build
COPY --from=build --chown=65532:65532 /app/package.json ./
USER 65532:65532
EXPOSE 3000
HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
    CMD ["bun", "-e", "const r = await fetch('http://127.0.0.1:3000/healthz'); process.exit(r.ok ? 0 : 1)"]
ENTRYPOINT ["bun", "./build"]

FROM oven/bun:${BUN_VERSION}-distroless AS relay
WORKDIR /app
ENV NODE_ENV=production \
    HOST=0.0.0.0 \
    PORT=8787
COPY --chown=65532:65532 relay/*.ts ./relay/
USER 65532:65532
EXPOSE 8787
HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
    CMD ["bun", "-e", "const r = await fetch('http://127.0.0.1:8787/healthz'); process.exit(r.ok ? 0 : 1)"]
ENTRYPOINT ["bun", "relay/server.ts"]
