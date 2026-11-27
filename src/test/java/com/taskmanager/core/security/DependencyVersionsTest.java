package com.taskmanager.core.security;

import io.netty.util.Version;
import org.apache.catalina.util.ServerInfo;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DependencyVersionsTest {
    @Test
    void managedPlatformExcludesAuditedTomcatAndNettyDnsVersions() {
        assertThat(ServerInfo.getServerNumber()).isNotEqualTo("11.0.20.0");
        assertThat(ServerInfo.getServerInfo()).doesNotEndWith("/11.0.20");
        var dns = Version.identify().get("netty-resolver-dns");
        assertThat(dns).isNotNull();
        assertThat(dns.artifactVersion()).isNotEqualTo("4.2.12.Final");
    }
}
