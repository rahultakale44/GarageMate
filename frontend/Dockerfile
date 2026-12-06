# ── Stage 1: Build ───────────────────────────────────────────────────────────
FROM node:20-alpine AS build

WORKDIR /app

# Install dependencies first (cached layer)
COPY package.json package-lock.json ./
RUN npm ci --silent

# Copy source
COPY . .

# VITE_API_BASE_URL and VITE_RAZORPAY_KEY_ID must be passed at build time
# via --build-arg (Vite bakes env vars into the bundle at build time)
ARG VITE_API_BASE_URL=http://localhost:5000/api
ARG VITE_RAZORPAY_KEY_ID=rzp_test_placeholder
ARG VITE_DEMO_MODE=false

ENV VITE_API_BASE_URL=${VITE_API_BASE_URL}
ENV VITE_RAZORPAY_KEY_ID=${VITE_RAZORPAY_KEY_ID}
ENV VITE_DEMO_MODE=${VITE_DEMO_MODE}

RUN npm run build

# ── Stage 2: Serve with Nginx ─────────────────────────────────────────────────
FROM nginx:alpine AS runtime

# Remove default nginx config
RUN rm /etc/nginx/conf.d/default.conf

# Custom nginx config: serve SPA, proxy /api and /ws to backend
COPY nginx.conf /etc/nginx/conf.d/garagemate.conf

# Copy built assets
COPY --from=build /app/dist /usr/share/nginx/html

EXPOSE 80

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
  CMD wget -qO- http://localhost/health || exit 1

CMD ["nginx", "-g", "daemon off;"]
