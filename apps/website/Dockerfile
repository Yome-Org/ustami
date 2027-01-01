# Build from the repository root, the pages show tasks and the privacy policy: docker build -f apps/website/Dockerfile -t ustami-website .
FROM --platform=$BUILDPLATFORM node:24-alpine@sha256:deb5d6677935319519001805859a80efb24b45a7e9e291f574809f3b938eba6f AS build
WORKDIR /app/apps/website
COPY apps/website/package.json apps/website/package-lock.json ./
RUN npm ci
COPY apps/website/index.html apps/website/server.ts apps/website/content.ts ./
COPY apps/website/public ./public
COPY apps/website/src ./src
RUN npm run build && npm prune --omit=dev

FROM node:24-alpine@sha256:deb5d6677935319519001805859a80efb24b45a7e9e291f574809f3b938eba6f
WORKDIR /app/apps/website
COPY --from=build /app/apps/website/package.json /app/apps/website/server.ts /app/apps/website/content.ts ./
COPY --from=build /app/apps/website/node_modules ./node_modules
COPY --from=build /app/apps/website/dist ./dist
COPY --from=build /app/apps/website/src/locales ./src/locales
COPY PRIVACY.md /app/
COPY content/telc-b1/exam.json /app/content/telc-b1/
COPY content/telc-b1/audio/media.json /app/content/telc-b1/audio/
COPY content/telc-b1/exercises /app/content/telc-b1/exercises
COPY content/telc-b1/locales /app/content/telc-b1/locales
COPY content/telc-b1/tasks /app/content/telc-b1/tasks
COPY content/telc-b1/writing /app/content/telc-b1/writing
ENV NODE_ENV=production WEBSITE_HOST=0.0.0.0
USER node
EXPOSE 8093
CMD ["node", "server.ts"]
