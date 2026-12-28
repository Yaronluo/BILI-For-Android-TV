# 安全与隐私反馈策略（Security Policy）

感谢你协助保护 BILI · Android TV 及其用户的安全与隐私。

## 适用范围

本策略适用于以下与安全或隐私相关的问题：

- 客户端本地凭证（Cookie / 账号会话）存储、账号与访客数据隔离缺陷；
- 统计或诊断脱敏边界绕过（如 Cookie、Token、搜索词、播放地址或账号信息泄露）；
- 局域网扫码下载服务或应用内更新安装流程的安全漏洞；
- `tools/diagnostic-service` 或 `tools/telemetry-service` 中的认证、权限、路径穿越或拒绝服务漏洞。

普通播放故障、界面焦点问题或功能建议，请直接提交 [GitHub Issue](https://github.com/Yaronluo/BILI-For-Android-TV/issues)。

## 如何私密报告

**请勿在公开 Issue、Pull Request 或 Discussions 中披露未修复的安全漏洞，也不要粘贴真实 Cookie、Token、账号信息或未脱敏日志。**

请通过 GitHub 的私密漏洞报告渠道提交：

1. 打开仓库页面的 **Security → Advisories → Report a vulnerability**（[私密报告入口](https://github.com/Yaronluo/BILI-For-Android-TV/security/advisories/new)）。
2. 在报告中尽量提供：
   - 影响的应用版本、构建渠道或服务端模块；
   - 最小复现步骤或问题代码位置；
   - 潜在影响范围与可能的修复建议（如有）。

## 响应与披露说明

- 本项目由个人维护，维护者会在确认问题后尽快回复并评估修复方案。
- 在修复版本发布前，请配合暂不公开漏洞细节；问题修复后将在发布说明或安全公告中同步说明。

## 支持的版本

目前仅对最新公开发布的正式版本提供安全与隐私修复支持，建议用户保持更新至 [Latest Release](https://github.com/Yaronluo/BILI-For-Android-TV/releases/latest)。
