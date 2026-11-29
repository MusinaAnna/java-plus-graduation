package ru.practicum.ewm.stats.avro;

public final class ActionWeights {

    private final double view;
    private final double register;
    private final double like;

    public ActionWeights(double view, double register, double like) {
        if (!Double.isFinite(view) || !Double.isFinite(register) || !Double.isFinite(like)
                || view <= 0.0 || register < view || like < register) {
            throw new IllegalArgumentException("Invalid action weights");
        }
        this.view = view;
        this.register = register;
        this.like = like;
    }

    public double weight(ActionTypeAvro actionType) {
        if (actionType == null) {
            throw new IllegalArgumentException("Action type cannot be null");
        }
        return switch (actionType) {
            case VIEW -> view;
            case REGISTER -> register;
            case LIKE -> like;
            default -> throw new IllegalArgumentException("Unknown action type: " + actionType);
        };
    }
}
