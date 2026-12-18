#include <libxml/HTMLparser.h>
#include <libxml/tree.h>
#include <stdlib.h>

// Use the system HTML decoder. No scripts, remote resources, or external DTDs.
static inline xmlDoc *bellParse(const char *data, int count) {
    return htmlReadMemory(data, count, NULL, "UTF-8",
        HTML_PARSE_NONET | HTML_PARSE_NOERROR | HTML_PARSE_NOWARNING | HTML_PARSE_RECOVER);
}
static inline const char *bellTag(xmlNode *node) {
    return (node->type == XML_ELEMENT_NODE) ? (const char *)node->name : "";
}
static inline const char *bellText(xmlNode *node) {
    return (node->type == XML_TEXT_NODE) ? (const char *)node->content : "";
}
static inline int bellSpan(xmlNode *node, const char *key) {
    xmlChar *raw = xmlGetProp(node, (const xmlChar *)key);
    if (!raw) return 1;
    char *end = NULL;
    long value = strtol((const char *)raw, &end, 10);
    int result = (end && !*end && value > 0 && value <= 256) ? (int)value : 0;
    xmlFree(raw);
    return result;
}
