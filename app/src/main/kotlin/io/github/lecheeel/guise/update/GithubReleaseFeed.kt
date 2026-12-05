package io.github.lecheeel.guise.update

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

private const val ATOM = "http://www.w3.org/2005/Atom"
private const val RELEASE_TAG_LINK = "$RELEASES_URL/tag/"

internal fun readReleaseFeed(document: String): Set<String> {
    val parser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        setInput(StringReader(document))
    }
    val versions = linkedSetOf<String>()
    var inEntry = false
    var hasFeed = false
    while (true) {
        when (parser.nextToken()) {
            XmlPullParser.END_DOCUMENT -> break
            XmlPullParser.DOCDECL -> error("Unexpected document type in GitHub release feed")
            XmlPullParser.START_TAG -> when (parser.depth) {
                1 -> {
                    require(parser.name == "feed" && parser.namespace == ATOM)
                    hasFeed = true
                }
                2 -> inEntry = parser.name == "entry" && parser.namespace == ATOM
                3 -> if (inEntry && parser.name == "link" && parser.namespace == ATOM &&
                    parser.getAttributeValue(null, "rel") == "alternate"
                ) {
                    val href = parser.getAttributeValue(null, "href").orEmpty()
                    if (href.startsWith(RELEASE_TAG_LINK)) {
                        releaseVersion(href.removePrefix(RELEASE_TAG_LINK))?.let(versions::add)
                    }
                }
            }
        }
    }
    require(hasFeed)
    return versions
}
