@echo off
title Music-C Web Companion (localhost:8765)
echo Dang khoi dong Music-C Web Companion tai http://localhost:8765 ...
echo (Giu cua so nay mo trong khi su dung tren trinh duyet, dong lai khi dung xong)
powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$root = '%~dp0'; $listener = New-Object System.Net.HttpListener; $listener.Prefixes.Add('http://localhost:8765/'); $listener.Start(); Start-Process 'http://localhost:8765/'; Write-Host 'San sang tai http://localhost:8765/'; while ($listener.IsListening) { $ctx = $listener.GetContext(); $bytes = [System.IO.File]::ReadAllBytes((Join-Path $root 'index.html')); $ctx.Response.ContentType = 'text/html; charset=utf-8'; $ctx.Response.ContentLength64 = $bytes.Length; $ctx.Response.OutputStream.Write($bytes, 0, $bytes.Length); $ctx.Response.Close() }"
