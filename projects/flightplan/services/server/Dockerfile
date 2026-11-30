# Self-hosted Flightplan: one container, one SQLite file in /data. No npm install: the server has
# no dependencies and Node runs its TypeScript directly.
FROM node:24-alpine
WORKDIR /app
COPY package.json ./
COPY src ./src
ENV FLIGHTPLAN_DB=/data/flightplan.db \
    FLIGHTPLAN_HOST=0.0.0.0 \
    FLIGHTPLAN_PORT=8790 \
    NODE_NO_WARNINGS=1
RUN mkdir -p /data && chown node:node /data
VOLUME /data
EXPOSE 8790
USER node
HEALTHCHECK --interval=30s --timeout=3s CMD wget -qO- http://127.0.0.1:8790/health >/dev/null || exit 1
ENTRYPOINT ["node", "src/main.ts"]
CMD ["serve"]
