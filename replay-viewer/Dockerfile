# syntax=docker/dockerfile:1

# The viewer with the relay in one server, built with Bun and run by Bun without a shell.
#   docker build -t replay-viewer .
ARG BUN_VERSION=1.5

# What it builds runs on every platform, so it is built on the one at hand.
FROM --platform=$BUILDPLATFORM oven/bun:${BUN_VERSION} AS build
WORKDIR /app
COPY package.json bun.lock bunfig.toml ./
RUN --mount=type=cache,target=/root/.bun/install/cache bun install --frozen-lockfile
COPY . .
RUN bun run build

FROM oven/bun:${BUN_VERSION}-distroless
WORKDIR /app
ENV NODE_ENV=production \
    HOST=0.0.0.0 \
    PORT=3000
COPY --from=build --chown=65532:65532 /app/build ./build
COPY --from=build --chown=65532:65532 /app/package.json /app/server.ts ./
COPY --from=build --chown=65532:65532 /app/relay ./relay
USER 65532:65532
EXPOSE 3000
HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
    CMD ["bun", "-e", "const r = await fetch('http://127.0.0.1:3000/healthz'); process.exit(r.ok ? 0 : 1)"]
ENTRYPOINT ["bun", "server.ts"]
