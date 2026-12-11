<?xml version="1.0"?>
<xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="1.0">

    <xsl:param name="agentChartsEnabled" select="'true'"/>

    <xsl:template name="agent-summary">
        <xsl:param name="rootNode"/>

        <div class="section" id="agents">
            <xsl:call-template name="headline-agent-summary"/>

            <div class="content">
                <xsl:call-template name="description-agent-summary"/>

                <xsl:if test="string($agentChartsEnabled) = 'true'">
                    <div class="charts">
                        <div class="chart">
                            <img>
                                <xsl:attribute name="src">charts/agents/All%20Agents/CpuUsage.webp</xsl:attribute>
                                <xsl:attribute name="alt">"charts/agents/All Agents/CpuUsage.webp"</xsl:attribute>
                            </img>
                        </div>
                    </div>
                </xsl:if>
            </div>
        </div>

    </xsl:template>

</xsl:stylesheet>
