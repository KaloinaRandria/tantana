package mg.working.tantana.entity.conversion;

import jakarta.persistence.Converter;
import mg.working.tantana.entity.StatutLivraison;

@Converter(autoApply = true)
public class ConvertisseurStatutLivraison extends ConvertisseurValeurSysteme<StatutLivraison> {

    public ConvertisseurStatutLivraison() {
        super(StatutLivraison.class);
    }
}
