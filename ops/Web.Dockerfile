FROM node:22-alpine AS build
WORKDIR /web
COPY material-management-system-vue/package*.json ./
RUN npm ci --include=dev --include=optional --no-fund --no-audit
COPY material-management-system-vue/index.html material-management-system-vue/vite.config.js ./
COPY material-management-system-vue/public/ ./public/
COPY material-management-system-vue/src/ ./src/
ENV VITE_API_BASE_URL=/api
RUN npm run build
FROM nginx:1.28-alpine
COPY ops/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /web/dist/ /usr/share/nginx/html/
HEALTHCHECK --interval=5s --timeout=3s --retries=10 CMD wget -q -O /dev/null http://127.0.0.1/login || exit 1
