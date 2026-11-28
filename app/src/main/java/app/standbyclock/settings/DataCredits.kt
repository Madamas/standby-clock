package app.standbyclock.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import app.standbyclock.R

private const val CC_BY = "https://creativecommons.org/licenses/by/4.0/"

/**
 * Credits for the data the app shows, with links, as the CC BY 4.0 licences ask:
 * Open-Meteo (weather, air quality), Copernicus CAMS (air quality source), GeoNames (city search).
 */
@Composable
fun DataCredits() {
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    val lines = listOf(
        linked(stringResource(R.string.credit_weather), link, "Open-Meteo.com" to "https://open-meteo.com/", "CC BY 4.0" to CC_BY),
        linked(stringResource(R.string.credit_air_quality), link, "Copernicus Atmosphere Monitoring Service" to "https://atmosphere.copernicus.eu/"),
        linked(stringResource(R.string.credit_city_search), link, "GeoNames" to "https://www.geonames.org/", "CC BY 4.0" to CC_BY),
    )
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        lines.forEach {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 2.dp))
        }
    }
}

/** Fills %1$s, %2$s… in [template] with tappable links (label to URL). */
private fun linked(template: String, style: TextLinkStyles, vararg links: Pair<String, String>): AnnotatedString =
    buildAnnotatedString {
        var rest = template
        while (rest.isNotEmpty()) {
            val m = Regex("%(\\d)\\\$s").find(rest)
            if (m == null) { append(rest); break }
            append(rest.substring(0, m.range.first))
            val (label, url) = links[m.groupValues[1].toInt() - 1]
            withLink(LinkAnnotation.Url(url, style)) { append(label) }
            rest = rest.substring(m.range.last + 1)
        }
    }
