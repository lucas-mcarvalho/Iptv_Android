package com.streamhub.iptv.core.catalog

/**
 * Logo dos canais conhecidos, para quando a lista não traz um (ou o endereço dela não abre). As imagens são do acervo
 * público github.com/tv-logo/tv-logos e baixadas na hora, como os logos das listas.
 */
object ChannelLogos {
    private const val BASE = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/"
    private val SPACES = Regex("\\s+")
    private val NOT_WORD = Regex("[^a-z0-9]+")

    /** Linhas "arquivo=chave,chave"; as chaves são as do `ChannelName.key` (sem espaço, acento nem marca de qualidade). */
    private fun table(folder: String, suffix: String, rows: String) = rows.trim().split(SPACES).flatMap { row ->
        val (file, keys) = row.split('=')
        keys.split(',').map { it to "$folder/$file-$suffix.png" }
    }

    internal val PATHS: Map<String, String> = (
        table("brazil", "br", """
            a-and-e=a&e,ae agro-mais=agromais arte1=arte1 axn=axn band=band,tvband,bandeirantes band-internacional=bandinternacional band-news=bandnews,bandnewstv
            band-sports=bandsports bis=bis,canalbis box-kids-tv=boxkids,boxkidstv canal-brasil=canalbrasil canal-empreender=canalempreender canal-gov=canalgov
            canal-off=canaloff,off canal-rural=canalrural cancao-nova-tv=cancaonova,tvcancaonova cartoon-network=cartoonnetwork,cartoon cartoonito=cartoonito
            cine-canal=cinecanal cinemax=cinemax cnn-brasil=cnnbrasil cnn-brasil-money=cnnmoney,cnnbrasilmoney difusora=difusora,tvdifusora discovery-kids=discoverykids
            discovery-turbo=discoveryturbo dreamworks-channel=dreamworks,dreamworkschannel dumdum=dumdum espn-4=espn4 espn-5=espn5 espn-extra=espnextra fish-tv=fishtv
            fox-sports-2=foxsports2 futura=futura,canalfutura ge-tv=getv globo=globo,tvglobo,redeglobo globo-news=globonews globoplay-novelas=globoplaynovelas,viva,canalviva
            gloob=gloob gloobinho=gloobinho gnt=gnt hbo=hbo,hbo1 hbo-2=hbo2 hbo-family=hbofamily hbo-mundi=hbomundi hbo-plus=hboplus,hbo+ hbo-pop=hbopop
            hbo-signature=hbosignature hbo-xtreme=hboxtreme ideal-tv=idealtv jovem-pan-news=jovempannews,jpnews,tvjovempannews jovem-pan-tv=jovempan,jovempantv
            megapix=megapix modo-viagem=modoviagem multishow=multishow novo-tempo=novotempo,tvnovotempo paramount-network=paramount,paramountnetwork play-tv=playtv
            polishop=polishop premiere=premiere,premierefc,premiereclubes prime-box-brazil=primeboxbrazil,primeboxbrasil rbi=rbi,rbitv rbtv=rbtv
            record=record,recordtv,tvrecord rede-record=rederecord record-news=recordnews rede-21=rede21 rede-cnt=cnt,redecnt rede-gospel=redegospel rede-tv=redetv
            rede-vida=redevida ric-record=ricrecord,rictv rit=rit,rittv sabor-and-arte=saborearte,sabor&arte sbt=sbt,tvsbt sbt-news=sbtnews shoptime=shoptime
            sony-channel=sony,sonychannel,canalsony sony-movies=sonymovies space=space sportv=sportv,sportv1 sportv2=sportv2 sportv3=sportv3 star-channel=starchannel
            studio-universal=studiouniversal tcm=tcm tele-cine-action=telecineaction tele-cine-cult=telecinecult tele-cine-fun=telecinefun tele-cine-pipoca=telecinepipoca
            tele-cine-premium=telecinepremium tele-cine-touch=telecinetouch terraviva=terraviva times-brasil-cnbc=timesbrasil,timesbrasilcnbc,cnbcbrasil tnt=tnt
            tnt-series=tntseries tooncast=tooncast trace-brasil=tracebrasil,tracebrazuca tv-aparecida=tvaparecida,aparecida tv-bahia=tvbahia tv-brasil=tvbrasil
            tv-camara=tvcamara tv-cultura=tvcultura,cultura tv-escola=tvescola tv-gazeta=tvgazeta,gazeta tv-meio=tvmeio tv-pai-eterno=tvpaieterno,paieterno
            tv-ra-tim-bum=tvratimbum,ratimbum tv-senado=tvsenado tv-sim=tvsim universal-tv=universal,universaltv,universalchannel usa=usa,usanetwork
            warner-channel=warner,warnerchannel,warnertv woohoo=woohoo x-sports=xsports zoomoo=zoomoo,zoomookids
        """) + table("world-latin-america", "lam", """
            animal-planet=animalplanet discovery-home-and-health=discoveryhomehealth,discoveryhome&health,discoveryh&h,discoveryhh,homehealth,home&health
            discovery-theater-hd=discoverytheater disney-channel=disneychannel disney-jr=disneyjr,disneyjunior disney-xd=disneyxd espn=espn,espn1 espn-2=espn2 espn-3=espn3
            espn-6=espn6 espn-7=espn7 film-and-arts=film&arts,filmarts,filmandarts fox-sports=foxsports,foxsports1 fx=fx history-channel=history,historychannel,thehistorychannel
            history-channel-2=history2,h2 nat-geo-kids=natgeokids national-geographic=natgeo,nationalgeographic national-geographic-wild=natgeowild nickelodeon=nickelodeon,nick
            star-life=starlife tnt-novelas=tntnovelas tnt-sports=tntsports
        """) + table("argentina", "ar", """
            amc=amc baby-tv=babytv boomerang=boomerang comedy-central=comedycentral discovery-channel=discovery,discoverychannel discovery-science=discoveryscience
            discovery-world-hd=discoveryworld euro-channel=eurochannel food-network=foodnetwork golf-channel=golfchannel hgtv=hgtv lifetime=lifetime mtv=mtv mtv-hits=mtvhits
            nba-tv=nbatv nick-jr=nickjr nick-music=nickmusic syfy=syfy tlc=tlc
        """) + table("international", "int", """
            bbc-world-news=bbcworldnews,bbcnews cnn-international=cnninternational,cnn dazn=dazn dazn1=dazn1 dazn2=dazn2 dw=dw fashion-tv=fashiontv
            investigation-discovery=investigationdiscovery,investigacaodiscovery,discoveryid,id travel-channel=travelchannel tv5-monde=tv5monde,tv5
        """) + table("united-states", "us", "adult-swim=adultswim e-entertainment=e,eentertainment,canale teen-nick=teennick") +
            table("united-kingdom", "uk", "love-nature=lovenature")
        ).toMap()

    /** Redes com afiliadas ("Globo SP", "SBT Rio") ou canais numerados ("Premiere 3"): o começo do nome basta. */
    private val NETWORKS = setOf(
        "globo", "tvglobo", "redeglobo", "sbt", "tvsbt", "record", "recordtv", "tvrecord", "band", "tvband", "redetv", "tvcultura", "premiere", "premierefc", "premiereclubes",
    )

    /** Depois do nome da rede, indicam outro canal e não uma afiliada. */
    private val NOT_AFFILIATE = setOf("play", "internacional", "international", "news", "sport", "sports", "esporte", "esportes", "kids", "fm", "radio", "plus", "series", "filmes", "novelas", "rural")

    fun of(name: String): String? {
        val path = PATHS[ChannelName.key(name)] ?: run {
            val words = Catalog.fold(ChannelName.display(name)).replace(COUNTRY, "").split(NOT_WORD).filter { it.isNotEmpty() }
            (words.size - 1 downTo 1).firstNotNullOfOrNull { n ->
                words.take(n).joinToString("").takeIf { it in NETWORKS && words[n] !in NOT_AFFILIATE }?.let { PATHS[it] }
            }
        }
        return path?.let { BASE + it }
    }

    private val COUNTRY = Regex("^(br|bra|brasil|pt)\\s*[-|:]\\s*")
}
