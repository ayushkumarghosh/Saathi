FROM python:3.13-alpine AS build
RUN apk add --no-cache git
WORKDIR /demo

COPY setup_demo.py ./
COPY integration/ integration/
RUN python setup_demo.py

COPY index.html landing.css landing.js saathi-handshake.png site.py ./
COPY fonts/ fonts/
COPY saathi/ saathi/
RUN python site.py --export

FROM nginx:stable-alpine
COPY --from=build /demo/dist/ /usr/share/nginx/html/
