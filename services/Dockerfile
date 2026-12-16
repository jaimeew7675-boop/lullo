# syntax=docker/dockerfile:1
# Lullo's services (signalling, relay credentials, alerts, health). Never handles video or sound.
# Base image pinned by digest (node 22 on Alpine); Dependabot proposes updates (.github/dependabot.yml).
FROM node:22-alpine@sha256:83d923b3c7447fd998cbada9d918d67f64efc7375a104f4ce681f0e8cd496400
ENV NODE_ENV=production LULLO_ENV=production PORT=8787 HOST=0.0.0.0 DATA_DIR=/data
WORKDIR /app
COPY package.json package-lock.json ./
# an optional extra CA (only behind a TLS-intercepting proxy): docker build --secret id=ca,src=/path/ca.pem
RUN --mount=type=secret,id=ca,required=false \
    if [ -s /run/secrets/ca ]; then export NODE_EXTRA_CA_CERTS=/run/secrets/ca; fi; \
    npm ci --omit=dev --no-audit --no-fund && npm cache clean --force
COPY bin ./bin
COPY src ./src
COPY static ./static
# runs as the unprivileged "node" user; /data holds the only state (bindings, subscriptions, salt), mode 0600
RUN mkdir -p /data && chown node:node /data
USER node
VOLUME /data
EXPOSE 8787
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
  CMD node -e "fetch('http://127.0.0.1:'+(process.env.PORT||8787)+'/healthz').then(r=>process.exit(r.ok?0:1),()=>process.exit(1))"
STOPSIGNAL SIGTERM
CMD ["node", "bin/lullo-services.js"]
