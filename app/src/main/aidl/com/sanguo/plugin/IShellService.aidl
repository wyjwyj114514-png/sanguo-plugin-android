package com.sanguo.plugin;

interface IShellService {
    void destroy() = 16777114;
    String runScript(String script) = 1;
}
