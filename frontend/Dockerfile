# syntax=docker/dockerfile:1
# Frontend image: build the Vite app on Node, serve dist/ with nginx (non-root) and proxy /api to the backend.

FROM node:24-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci
COPY . .
# Relative API base: the browser calls /api/v1 on the same origin and nginx forwards it to the backend,
# so no backend address or CORS setting is baked into the bundle. `npm run dev` keeps its own default.
ARG VITE_API_BASE_URL=/api/v1
ENV VITE_API_BASE_URL=${VITE_API_BASE_URL}
RUN npm run build

FROM nginxinc/nginx-unprivileged:stable-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 8080
