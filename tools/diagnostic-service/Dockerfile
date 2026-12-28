FROM node:22-alpine
WORKDIR /service
COPY package.json server.mjs receiver.mjs store.mjs zip.mjs admin.html admin.js ./
ENV HOST=0.0.0.0 PORT=8787 DIAGNOSTIC_DATA_DIR=/data
RUN mkdir /data && chown node:node /data
USER node
EXPOSE 8787
CMD ["node", "server.mjs"]
