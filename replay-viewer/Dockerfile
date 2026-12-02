# The replay viewer as a container: built and served with Bun.
FROM oven/bun:1.3.14-alpine AS build
WORKDIR /app
COPY package.json bun.lock bunfig.toml ./
RUN bun install --frozen-lockfile
COPY . .
# The types and checks generated from the server's schemas are committed.
RUN bun run build

FROM oven/bun:1.3.14-alpine
WORKDIR /app
COPY --from=build /app/dist ./dist
COPY server/server.ts ./server/server.ts
USER bun
ENV PORT=8080
EXPOSE 8080
CMD ["bun", "server/server.ts"]
