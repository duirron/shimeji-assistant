FROM node:22-alpine
WORKDIR /app
COPY package.json ./
RUN npm install --omit=dev && npm cache clean --force
COPY *.js release-key.pub ./
COPY public ./public
# The token and the known computers (a volume in docker-compose.yml)
RUN mkdir -p /data && chown node:node /data
USER node
ENV PORT=3000
EXPOSE 3000
HEALTHCHECK CMD wget -qO- http://127.0.0.1:3000/health || exit 1
CMD ["node", "server.js"]
