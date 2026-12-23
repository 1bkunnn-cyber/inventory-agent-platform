FROM python:3.12-slim
RUN pip install --no-cache-dir "mcp>=1.23,<2"
WORKDIR /app
COPY server.py warehouse.py ./
ENV CARRIER_BIND=0.0.0.0
USER 10001:10001
CMD ["python","-B","server.py"]
