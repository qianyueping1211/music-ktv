FROM golang:1.23-alpine AS builder
WORKDIR /src
COPY go.mod ./
COPY . .
RUN go mod tidy && CGO_ENABLED=0 GOOS=linux go build -ldflags="-s -w" -o /out/music-ktv-server ./cmd/server

FROM alpine:3.20
RUN apk add --no-cache ca-certificates tzdata ffmpeg
WORKDIR /app
COPY --from=builder /out/music-ktv-server /app/music-ktv-server
EXPOSE 8080 18080/udp
VOLUME ["/data/music", "/data/downloads", "/data/cache", "/data/db"]
ENTRYPOINT ["/app/music-ktv-server"]
