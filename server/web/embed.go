package web

import "embed"

//go:embed mobile/* admin/*
var Assets embed.FS
