#!/usr/bin/env bash
set -e
cd "$(dirname "$0")"
mkdir -p out
javac -d out src/com/eshaan/crawler/ui/*.java
java -cp out com.eshaan.crawler.ui.CrawlerUiApp
