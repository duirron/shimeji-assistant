FROM node:22-alpine
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --omit=dev && npm cache clean --force
COPY *.js release-key.pub ./
COPY public ./public
# The token and the known computers (a volume in docker-compose.yml)
RUN mkdir -p /data /backup && chown node:node /data /backup
USER node
ENV PORT=3000
EXPOSE 3000
# Short interval: the proxy only sends visitors here after the first good answer
HEALTHCHECK --interval=5s --timeout=3s --retries=5 CMD wget -qO- http://127.0.0.1:3000/health || exit 1
CMD ["node", "server.js"]
