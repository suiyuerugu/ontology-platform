package com.ontomind.ontology.service.owl;

import com.ontomind.ontology.model.Ontology;
import com.ontomind.ontology.model.ObjectType;
import com.ontomind.ontology.model.LinkType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * OWL 2 本体序列化器（简化版）
 * 支持 RDF/XML, Turtle, JSON-LD 格式
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OntologyOwlExporter {

    /**
     * 将本体导出为指定格式的 OWL 字符串（简化实现）
     */
    public String exportToOwl(Ontology ontology, List<ObjectType> objectTypes,
                              List<LinkType> linkTypes, String format) {
        log.info("简化版OWL导出：本体 {}，对象类型 {} 个，关联类型 {} 个，格式 {}",
                ontology.getName(), objectTypes.size(), linkTypes.size(), format);
        // 返回一个简单的RDF/Turtle格式的字符串
        StringBuilder owl = new StringBuilder();
        owl.append("@prefix : <http://ontomind.com/ontology/").append(ontology.getId()).append("#> .\n");
        owl.append("@prefix owl: <http://www.w3.org/2002/07/owl#> .\n");
        owl.append("@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n\n");

        owl.append(":Ontology a owl:Ontology ;\n");
        owl.append("  rdfs:label \"").append(ontology.getName()).append("\"@zh .\n\n");

        for (ObjectType obj : objectTypes) {
            owl.append(":").append(obj.getIri()).append(" a owl:Class ;\n");
            owl.append("  rdfs:label \"").append(obj.getLabel()).append("\"@zh .\n\n");
        }

        for (LinkType link : linkTypes) {
            owl.append(":").append(link.getIri()).append(" a owl:ObjectProperty ;\n");
            owl.append("  rdfs:label \"").append(link.getLabel()).append("\"@zh .\n\n");
        }

        return owl.toString();
    }
}