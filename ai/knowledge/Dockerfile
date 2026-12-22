FROM python:3.12-slim
WORKDIR /srv
RUN pip install --no-cache-dir "psycopg[binary]==3.2.9"
COPY manual.md search.py tenant_index.py ./
USER 65534
ENV KB_BIND=0.0.0.0
CMD ["python","search.py"]
