FROM python:3.13-slim
WORKDIR /app
RUN pip install --no-cache-dir psycopg[binary]==3.2.6
COPY server.py schema.sql ./
USER 65534:65534
EXPOSE 8080
CMD ["python", "server.py"]
