<?xml version="1.0"?>
<xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="1.0">

    <xsl:template name="timer-row-value-tds">
        <xsl:param name="type"/>
        
        <xsl:if test="$type = 'request'">
			<!-- distinct -->
			<xsl:call-template name="timer-cell">
	            <xsl:with-param name="node" select="urls/total"/>
	            <xsl:with-param name="isInverse" select="true()"/>
	            <xsl:with-param name="format" select="'#,##0'"/>
	        </xsl:call-template>
		</xsl:if>

        <!-- count -->
        <xsl:call-template name="timer-cell">
            <xsl:with-param name="node" select="count"/>
            <xsl:with-param name="isInverse" select="true()"/>
            <xsl:with-param name="format" select="'#,##0'"/>
        </xsl:call-template>

        <!-- count per sec -->
        <xsl:call-template name="timer-cell">
            <xsl:with-param name="node" select="countPerSecond"/>
            <xsl:with-param name="isInverse" select="true()"/>
            <xsl:with-param name="format" select="'#,##0.0'"/>
        </xsl:call-template>

        <!-- count per minute -->
        <xsl:call-template name="timer-cell">
            <xsl:with-param name="node" select="countPerMinute"/>
            <xsl:with-param name="isInverse" select="true()"/>
            <xsl:with-param name="format" select="'#,##0.0'"/>
        </xsl:call-template>

        <!-- count per hour -->
        <xsl:call-template name="timer-cell">
            <xsl:with-param name="node" select="countPerHour"/>
            <xsl:with-param name="isInverse" select="true()"/>
            <xsl:with-param name="format" select="'#,##0'"/>
        </xsl:call-template>

        <!-- errors -->
        <xsl:call-template name="timer-cell">
            <xsl:with-param name="node" select="errors"/>
            <xsl:with-param name="format" select="'#,##0'"/>
        </xsl:call-template>

        <!-- events -->
        <xsl:if test="$type = 'transaction'">
            <xsl:call-template name="timer-cell">
                <xsl:with-param name="node" select="events"/>
                <xsl:with-param name="format" select="'#,##0'"/>
            </xsl:call-template>
        </xsl:if>

        <!-- mean -->
        <xsl:call-template name="timer-cell">
            <xsl:with-param name="node" select="mean"/>
            <xsl:with-param name="format" select="'#,##0'"/>
        </xsl:call-template>

        <!-- min -->
        <xsl:call-template name="timer-cell">
            <xsl:with-param name="node" select="min"/>
            <xsl:with-param name="format" select="'#,##0'"/>
        </xsl:call-template>

        <!-- max -->
        <xsl:call-template name="timer-cell">
            <xsl:with-param name="node" select="max"/>
            <xsl:with-param name="format" select="'#,##0'"/>
        </xsl:call-template>

        <!-- deviation -->
        <xsl:call-template name="timer-cell">
            <xsl:with-param name="node" select="deviation"/>
            <xsl:with-param name="format" select="'#,##0'"/>
        </xsl:call-template>
        
        <!-- Pxx values (aligned to the table header percentile columns in summary) -->
        <xsl:variable name="currentRow" select="."/>
        <xsl:variable name="headerPercentiles"
            select="self::*[local-name(..) = 'summary']/percentiles/* | /testreport/summary/*[local-name() = local-name($currentRow/..)]/percentiles/*"/>
        <xsl:for-each select="$headerPercentiles">
            <xsl:variable name="pName" select="local-name()"/>
            <xsl:variable name="matchingNode" select="$currentRow/percentiles/*[local-name() = $pName]"/>
            <xsl:choose>
                <xsl:when test="count($matchingNode) &gt; 0">
                    <xsl:call-template name="timer-cell">
                        <xsl:with-param name="node" select="$matchingNode"/>
                        <xsl:with-param name="format" select="'#,##0'"/>
                    </xsl:call-template>
                </xsl:when>
                <xsl:otherwise>
                    <td class="value number"/>
                </xsl:otherwise>
            </xsl:choose>
        </xsl:for-each>
    </xsl:template>
    
    <xsl:template name="timer-row">
        <xsl:param name="type"/>

        <tr>
            <!-- name -->
            <td class="key">
                <div class="trunc-cell">
                    <span class="trunc-text">
                        <xsl:attribute name="title"><xsl:value-of select="normalize-space(name)" /></xsl:attribute>
                        <xsl:value-of select="name" />
                    </span>
                </div>
            </td>
            
            <xsl:call-template name="timer-row-value-tds">
                <xsl:with-param name="type" select="$type"/>
            </xsl:call-template>
        </tr>
    </xsl:template>

    <xsl:template name="timer-summary-row">
        <xsl:param name="type"/>
        <xsl:param name="rows-in-table"/>

        <tr class="totals">
            <xsl:call-template name="create-totals-td">
                <xsl:with-param name="rows-in-table" select="$rows-in-table" />
    	    </xsl:call-template>
            
            <xsl:call-template name="timer-row-value-tds">
                <xsl:with-param name="type" select="$type"/>
            </xsl:call-template>
        </tr>
    </xsl:template>

</xsl:stylesheet>
