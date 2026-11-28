FROM nginx:stable-alpine

RUN apk add --no-cache openssl && rm /etc/nginx/conf.d/default.conf
COPY *.template /opt/sigma-gateway/
COPY --chmod=755 start.sh /opt/sigma-gateway/start.sh

EXPOSE 80 443 8444
ENTRYPOINT ["/opt/sigma-gateway/start.sh"]
