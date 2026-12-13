FROM node:24.22.3-alpine AS build
RUN npm install --global npm@11.20.0
WORKDIR /build
COPY frontend/package*.json ./
RUN if [ -f package-lock.json ]; then npm ci; else echo 'WARNING: initial build without lockfile' >&2; npm install; fi
COPY frontend/ ./
RUN npm run typecheck && npm test && npm run build

FROM nginx:stable-alpine
COPY deploy/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /build/dist/ /usr/share/nginx/html/
