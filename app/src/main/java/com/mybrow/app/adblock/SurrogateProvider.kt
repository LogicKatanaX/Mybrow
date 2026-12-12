package com.mybrow.app.adblock

/**
 * Provides harmless JavaScript surrogate stubs ("redirect" resources in uBlock Origin style)
 * so anti-adblock scripts and video players expecting ad SDKs proceed without errors or walls.
 */
object SurrogateProvider {

    data class SurrogateScript(
        val id: String,
        val mimeType: String,
        val body: String
    )

    private val ADSBYGOOGLE_SHIM = """
        (function(){
          var noop=function(){};
          window.canRunAds=true;
          window.google_ad_status=1;
          var arr=window.adsbygoogle;
          if(!Array.isArray(arr)){arr=[];}
          arr.loaded=true;
          arr.push=function(o){try{if(o&&typeof o.callback==='function'){o.callback();}}catch(_){}return 1;};
          window.adsbygoogle=arr;
        })();
    """.trimIndent()

    private val IMA3_SHIM = """
        (function(){
          var noop=function(){};
          var g=window.google=window.google||{};
          var ima=g.ima=g.ima||{};
          ima.VERSION='3.0.0';
          ima.settings={setVpaidMode:noop,setLocale:noop,setPlayerType:noop,setPlayerVersion:noop,setAutoPlayAdBreaks:noop};
          ima.AdDisplayContainer=function(){return{initialize:noop,destroy:noop};};
          ima.AdsRequest=function(){};
          ima.AdsRenderingSettings=function(){};
          ima.AdEvent={Type:{ALL_ADS_COMPLETED:'allAdsCompleted',COMPLETE:'complete',CONTENT_RESUME_REQUESTED:'contentResumeRequested',LOADED:'loaded',STARTED:'started'}};
          ima.AdErrorEvent={Type:{AD_ERROR:'adError'}};
          ima.AdsManagerLoadedEvent={Type:{ADS_MANAGER_LOADED:'adsManagerLoaded'}};
          ima.AdsLoader=function(){
            var listeners={};
            this.addEventListener=function(t,fn){(listeners[t]=listeners[t]||[]).push(fn);};
            this.removeEventListener=noop;
            this.contentComplete=noop;
            this.destroy=noop;
            this.requestAds=function(){
              var list=listeners[ima.AdErrorEvent.Type.AD_ERROR]||[];
              setTimeout(function(){
                list.forEach(function(fn){try{fn({getError:function(){return{getMessage:function(){return 'No ads';},getType:function(){return 'adLoadError';}};}});}catch(_){}});
              },10);
            };
          };
        })();
    """.trimIndent()

    private val GPT_SHIM = """
        (function(){
          var noop=function(){};
          var chain=function(){var o={};['addService','defineSizeMapping','setTargeting','setCollapseEmptyDiv','setCategoryExclusion','clearTargeting'].forEach(function(k){o[k]=function(){return o;};});return o;};
          var pub={addEventListener:noop,removeEventListener:noop,enableSingleRequest:noop,collapseEmptyDivs:noop,disableInitialLoad:noop,refresh:noop,clear:noop,setTargeting:function(){return pub;},getSlots:function(){return[];}};
          var gt=window.googletag=window.googletag||{};
          gt.apiReady=true;
          gt.cmd=gt.cmd||[];
          var origPush=gt.cmd.push?gt.cmd.push.bind(gt.cmd):noop;
          gt.cmd.push=function(fn){try{if(typeof fn==='function')fn();}catch(_){}return 1;};
          gt.pubads=function(){return pub;};
          gt.defineSlot=chain;
          gt.defineOutOfPageSlot=chain;
          gt.sizeMapping=function(){var s={addSize:function(){return s;},build:function(){return[];}};return s;};
          gt.enableServices=noop;
          gt.display=noop;
          gt.destroySlots=noop;
        })();
    """.trimIndent()

    private val BLOCKADBLOCK_SHIM = """
        (function(){
          var noop=function(){};
          function BAB(){return this;}
          BAB.prototype={check:function(){return this;},clearEvent:function(){return this;},emitEvent:function(){return this;},on:function(d,f){if(!d&&typeof f==='function')setTimeout(f,1);return this;},onDetected:function(){return this;},onNotDetected:function(f){if(typeof f==='function')setTimeout(f,1);return this;},setOption:function(){return this;}};
          window.BlockAdBlock=BAB;
          window.FuckAdBlock=BAB;
          window.blockAdBlock=new BAB();
          window.fuckAdBlock=new BAB();
          window.canRunAds=true;
        })();
    """.trimIndent()

    private val GENERIC_AD_PROBE_SHIM = """
        (function(){
          window.canRunAds=true;
          window.isAdBlockActive=false;
          window.adblock=false;
          window.noAdBlock=true;
        })();
    """.trimIndent()

    fun matchSurrogate(url: String): SurrogateScript? {
        val lower = url.lowercase()
        return when {
            lower.contains("pagead/js/adsbygoogle.js") || lower.contains("googlesyndication.com/pagead/show_ads.js") ->
                SurrogateScript("adsbygoogle", "application/javascript", ADSBYGOOGLE_SHIM)
            lower.contains("imasdk.googleapis.com/js/sdkloader/ima3") ->
                SurrogateScript("ima3", "application/javascript", IMA3_SHIM)
            lower.contains("securepubads.g.doubleclick.net/tag/js/gpt.js") ||
                lower.contains("googletagservices.com/tag/js/gpt.js") ->
                SurrogateScript("gpt", "application/javascript", GPT_SHIM)
            lower.contains("fuckadblock") || lower.contains("blockadblock") || lower.contains("detectadblock") ->
                SurrogateScript("blockadblock", "application/javascript", BLOCKADBLOCK_SHIM)
            lower.endsWith("/ads.js") || lower.contains("/ads.js?") ||
                lower.endsWith("/adframe.js") || lower.contains("/prebid.js") ->
                SurrogateScript("ads_probe", "application/javascript", GENERIC_AD_PROBE_SHIM)
            else -> null
        }
    }
}
